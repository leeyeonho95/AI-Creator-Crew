package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import javax.crypto.spec.SecretKeySpec;

import jakarta.servlet.http.Cookie;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.ssafy.aicc.studio.application.StudioResultRetryWorker;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * studio-service 가 혼자 떠서 생성 → 결과 수신 → 작품 등록 → 목록 → 정산까지 해내는가(MSA 5단계). 테스트 DB 에는 app 의
 * migration 을 그대로 적용하고(전환기 정본), 서비스는 studio schema 만 본다. 작품·지갑·체인은 가짜 내부 API 서버 하나가
 * 답한다(Artwork·Identity·Blockchain Service 대역). 큐는 실제 RabbitMQ 다.
 */
@AutoConfigureMockMvc
@SpringBootTest(properties = {
		"AICC_SERVICE_INTERNAL_KEY=" + StudioServiceHttpTests.KEY,
		"JWT_SECRET_BASE64=" + StudioServiceHttpTests.SECRET,
		"CSRF_COOKIE_SECURE=false",
		"MINIO_PUBLIC_ENDPOINT=http://127.0.0.1:9000",
		"MINIO_ACCESS_KEY=test",
		"MINIO_SECRET_KEY=test-secret",
		"MINIO_BUCKET=test",
		"RABBITMQ_USERNAME=guest",
		"RABBITMQ_PASSWORD=guest",
		// 재시도·리퍼는 테스트가 직접 부른다
		"STUDIO_REAPER_ENABLED=false",
		"STUDIO_RESULT_RETRY_ENABLED=false"
})
class StudioServiceHttpTests {

	static final String SECRET = "c3R1ZGlvLXNlcnZpY2UtdGVzdC1zZWNyZXQtMzJieXRlcyEhISE=";
	static final String KEY = "studio-service-key";
	private static final String WALLET = "0x" + "ab".repeat(20);
	private static final long ARTWORK_ID = 777_777L;

	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
	// 포트가 열린 뒤에도 브로커가 준비되기 전이면 연결이 끊긴다(전체 테스트에서 EOFException). 기동 완료 로그를 기다린다
	static final GenericContainer<?> RABBITMQ = new GenericContainer<>(DockerImageName.parse("rabbitmq:3.13-alpine"))
			.withExposedPorts(5672)
			.waitingFor(Wait.forLogMessage(".*Server startup complete.*", 1).withStartupTimeout(Duration.ofMinutes(2)));
	/** 생성물 등록이 돌려줄 상태. 503 이면 Artwork 장애다 */
	static final AtomicInteger REGISTRATION_STATUS = new AtomicInteger(200);
	static final AtomicInteger REGISTRATIONS = new AtomicInteger();
	static final HttpServer INTERNAL = fakeInternalApis();

	static {
		POSTGRES.start();
		RABBITMQ.start();
		Flyway.configure()
				.dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
				.locations("filesystem:../../app/src/main/resources/db/migration")
				.load()
				.migrate();
		// 큐의 주인은 EC2 라 서비스는 선언하지 않는다. 테스트가 미리 만든다
		ConnectionFactory factory = new ConnectionFactory();
		factory.setHost(RABBITMQ.getHost());
		factory.setPort(RABBITMQ.getMappedPort(5672));
		try (Connection connection = factory.newConnection(); Channel channel = connection.createChannel()) {
			channel.queueDeclare("gpu_queue", true, false, false, null);
			channel.queueDeclare("gpu_result_queue", true, false, false, null);
		} catch (Exception exception) {
			throw new IllegalStateException(exception);
		}
	}

	/** Artwork·Identity·Blockchain Service 내부 API 대역. 키가 틀리면 401 */
	private static HttpServer fakeInternalApis() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/internal/v1/users/", exchange -> respond(exchange, 200,
					"{\"data\":{\"userId\":\"1\",\"status\":\"ACTIVE\",\"role\":\"USER\",\"walletAddress\":\""
							+ WALLET + "\"}}"));
			server.createContext("/internal/v1/wallets/", exchange -> respond(exchange, 200,
					"{\"data\":{\"walletAddress\":\"" + WALLET + "\",\"amountRaw\":\"100" + "0".repeat(18)
							+ "\",\"decimals\":18,\"symbol\":\"CREW\",\"blockNumber\":\"1\"}}"));
			server.createContext("/internal/v1/receipts/", exchange -> respond(exchange, 200,
					"{\"data\":{\"status\":\"CONFIRMED\"}}"));
			server.createContext("/internal/v1/artworks/generated", exchange -> {
				REGISTRATIONS.incrementAndGet();
				int status = REGISTRATION_STATUS.get();
				respond(exchange, status, status == 200
						? "{\"data\":{\"artworkId\":" + ARTWORK_ID + ",\"reused\":false}}"
						: "{\"code\":\"EXTERNAL_SERVICE_UNAVAILABLE\"}");
			});
			server.createContext("/internal/v1/artworks/summaries:batch-get", exchange -> respond(exchange, 200,
					"{\"data\":{\"items\":[{\"artworkId\":\"" + ARTWORK_ID + "\",\"status\":\"ANALYSIS_PENDING\","
							+ "\"hidden\":true}]}}"));
			server.start();
			return server;
		} catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}

	private static void respond(HttpExchange exchange, int status, String json) throws IOException {
		boolean authorized = KEY.equals(exchange.getRequestHeaders().getFirst("X-Internal-Api-Key"));
		byte[] body = (authorized ? json : "{\"code\":\"UNAUTHENTICATED\"}").getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(authorized ? status : 401, body.length);
		exchange.getResponseBody().write(body);
		exchange.close();
	}

	@DynamicPropertySource
	static void infrastructure(DynamicPropertyRegistry registry) {
		String internal = "http://127.0.0.1:" + INTERNAL.getAddress().getPort();
		registry.add("DB_HOST", POSTGRES::getHost);
		registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl() + "&currentSchema=studio");
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("RABBITMQ_HOST", RABBITMQ::getHost);
		registry.add("RABBITMQ_PORT", () -> RABBITMQ.getMappedPort(5672));
		registry.add("ARTWORK_SERVICE_BASE_URL", () -> internal);
		registry.add("IDENTITY_SERVICE_BASE_URL", () -> internal);
		registry.add("BLOCKCHAIN_SERVICE_BASE_URL", () -> internal);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private RabbitTemplate rabbit;

	@Autowired
	private StudioResultRetryWorker retryWorker;

	/**
	 * 생성 요청이 큐에 가고, Artwork 가 멈춘 동안 온 결과는 RESULT_RECEIVED 로 남았다가 Artwork 가 돌아오면 등록된다.
	 * 만든 그림 목록은 작품 상태를 Artwork 에 물어 붙이고, 정산은 지갑(Identity)과 영수증(Blockchain)을 확인한다.
	 */
	@Test
	void generatesReceivesRegistersListsAndSettles() throws Exception {
		long userId = Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000_000L) + 1_000;
		Cookie cookie = accessCookie(userId);

		mockMvc.perform(get("/api/studio/models").cookie(cookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[?(@.id == 'sdxl-base')]").exists());
		mockMvc.perform(get("/api/tokens/balance").cookie(cookie))
				.andExpect(status().isOk());

		String generated = mockMvc.perform(post("/api/studio/generate").cookie(cookie).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"modelId\":\"sdxl-base\",\"prompt\":\"a watercolor cat\",\"aspect\":\"1:1\","
								+ "\"resolution\":1024}"))
				.andExpect(status().isAccepted())
				.andReturn().getResponse().getContentAsString();
		String jobId = generated.replaceAll(".*\"jobId\":\"([^\"]+)\".*", "$1");
		Message published = rabbit.receive("gpu_queue", 5_000);
		assertThat(published).isNotNull();
		assertThat(new String(published.getBody(), StandardCharsets.UTF_8)).contains(jobId);

		// Artwork 가 멈춘 동안 결과가 온다
		REGISTRATION_STATUS.set(503);
		String outputKey = jdbc.sql("SELECT output_key FROM studio_generate_jobs WHERE request_id = CAST(:id AS uuid)")
				.param("id", jobId).query(String.class).single();
		rabbit.send("", "gpu_result_queue", new Message(("""
				{"job_id":"%s","status":"success","elapsed_ms":8600,
				 "result":{"images":[{"object_key":"%s","width":1024,"height":1024,"seed":42}]}}
				""".formatted(jobId, outputKey)).getBytes(StandardCharsets.UTF_8)));
		assertThat(awaitStatus(jobId, "RESULT_RECEIVED")).isTrue();
		mockMvc.perform(get("/api/studio/jobs/{id}", jobId).cookie(cookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("running"));

		// 돌아오면 같은 키로 다시 불러 끝낸다
		REGISTRATION_STATUS.set(200);
		jdbc.sql("UPDATE studio_generate_jobs SET result_next_attempt_at = now() - interval '1 second'"
				+ " WHERE request_id = CAST(:id AS uuid)").param("id", jobId).update();
		assertThat(retryWorker.retryDue()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT status || ':' || artwork_id FROM studio_generate_jobs"
						+ " WHERE request_id = CAST(:id AS uuid)")
				.param("id", jobId).query(String.class).single()).isEqualTo("SUCCEEDED:" + ARTWORK_ID);

		mockMvc.perform(get("/api/studio/creations").cookie(cookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[0].workId").value(Long.toString(ARTWORK_ID)))
				.andExpect(jsonPath("$.data[0].submitted").value(false));

		mockMvc.perform(post("/api/studio/jobs/{id}/settle", jobId).cookie(cookie).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"txHash\":\"0x" + "12".repeat(32) + "\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("CONFIRMED"));
		assertThat(jdbc.sql("SELECT settle_tx_hash FROM studio_generate_jobs WHERE request_id = CAST(:id AS uuid)")
				.param("id", jobId).query(String.class).single()).isEqualTo("0x" + "12".repeat(32));

		// 토큰 내역의 Studio 몫. 키 없이는 거절한다
		int hold = jdbc.sql("SELECT hold_amount FROM studio_generate_jobs WHERE request_id = CAST(:id AS uuid)")
				.param("id", jobId).query(Integer.class).single();
		mockMvc.perform(get("/internal/v1/users/{id}/studio-wallet-entries", userId).header("X-Internal-Api-Key", KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.entries[0].reason").value("STUDIO_GENERATE"))
				.andExpect(jsonPath("$.data.entries[0].amount").value(-hold))
				.andExpect(jsonPath("$.data.entries[0].txHash").value("0x" + "12".repeat(32)))
				.andExpect(jsonPath("$.data.spent").value(hold));
		mockMvc.perform(get("/internal/v1/users/{id}/studio-wallet-entries", userId))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/internal/v1/users/{id}/studio-wallet-entries", userId).header("X-Internal-Api-Key", "x"))
				.andExpect(status().isUnauthorized());
	}

	/** 이 서비스 몫이 아닌 경로(작품·분류·출품·내부 API)는 답하지 않는다 */
	@Test
	void refusesPathsItDoesNotOwn() throws Exception {
		Cookie cookie = accessCookie(42L);
		for (String path : List.of("/api/works", "/api/users/me", "/api/studio/works/1/classification",
				"/api/play/availability", "/internal/v1/artworks/generated")) {
			int status = mockMvc.perform(get(path).cookie(cookie)).andReturn().getResponse().getStatus();
			assertThat(status).as(path).isIn(401, 403);
		}
		int classify = mockMvc.perform(post("/api/studio/classify").cookie(cookie).with(csrf()))
				.andReturn().getResponse().getStatus();
		assertThat(classify).isIn(401, 403);
		mockMvc.perform(get("/api/studio/models")).andExpect(status().isUnauthorized());
	}

	private boolean awaitStatus(String jobId, String expected) throws InterruptedException {
		for (int attempt = 0; attempt < 100; attempt++) {
			String status = jdbc.sql("SELECT status FROM studio_generate_jobs WHERE request_id = CAST(:id AS uuid)")
					.param("id", jobId).query(String.class).single();
			if (expected.equals(status)) {
				return true;
			}
			Thread.sleep(100);
		}
		return false;
	}

	private static Cookie accessCookie(long userId) {
		NimbusJwtEncoder encoder = NimbusJwtEncoder.withSecretKey(
				new SecretKeySpec(Base64.getDecoder().decode(SECRET), "HmacSHA256"))
				.algorithm(MacAlgorithm.HS256).build();
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder()
				.issuer("aicc-backend")
				.audience(List.of("aicc-api"))
				.subject(Long.toString(userId))
				.issuedAt(now)
				.expiresAt(now.plusSeconds(600))
				.claim("token_type", "access")
				.claim("role", "USER")
				.claim("status", "ACTIVE")
				.build();
		String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
				.getTokenValue();
		return new Cookie("AICC_ACCESS_TOKEN", token);
	}
}
