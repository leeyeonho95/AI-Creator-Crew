package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import javax.crypto.spec.SecretKeySpec;

import jakarta.servlet.http.Cookie;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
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
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * mentoring-service 가 혼자 떠서 멘토 찾기 → 프로필 → 요청(예치 확인) → 요청함·대화 → 답변까지 해내는가(6단계 정책 2). 테스트 DB 에는
 * app 의 migration 을 그대로 적용하고(전환기 정본), 서비스는 mentoring schema 만 본다. 계정·성적·작품·체인은 가짜 내부 API 서버 하나가
 * 답한다(Identity·Evaluation·Artwork·Blockchain Service 대역).
 */
@AutoConfigureMockMvc
@SpringBootTest(properties = {
		"AICC_SERVICE_INTERNAL_KEY=" + MentoringServiceHttpTests.KEY,
		"JWT_SECRET_BASE64=" + MentoringServiceHttpTests.SECRET,
		"CSRF_COOKIE_SECURE=false",
		"MINIO_PUBLIC_ENDPOINT=http://127.0.0.1:9000",
		"MINIO_ACCESS_KEY=test",
		"MINIO_SECRET_KEY=test-secret",
		"MINIO_BUCKET=test",
		// 답변 직후 지급 의도 전달을 본다. 재확인 worker 는 테스트 동안 돌지 않게 늦춘다
		"MENTORING_RELEASE_ENABLED=true",
		"MENTORING_RELEASE_RECONCILIATION_DELAY=1h",
		"MENTORING_REFUND_ENABLED=false"
})
class MentoringServiceHttpTests {

	static final String SECRET = "bWVudG9yaW5nLXNlcnZpY2UtdGVzdC1zZWNyZXQtMzJieXRlcyE=";
	static final String KEY = "mentoring-service-key";
	private static final long ASKER = 910_001L;
	private static final long MENTOR = 910_002L;
	private static final long ARTWORK_ID = 880_001L;
	private static final String ASKER_WALLET = "0x" + "a1".repeat(20);
	private static final String MENTOR_WALLET = "0x" + "b2".repeat(20);
	private static final String TX = "0x" + "c3".repeat(32);

	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
	/** Identity 가 답할 계정 상태. 없으면 ACTIVE */
	static final Map<Long, String> STATUS = new ConcurrentHashMap<>();
	static final AtomicInteger RELEASES = new AtomicInteger();
	/** Blockchain Service 재처리가 돌려줄 결과. null 이면 503(체인을 읽지 못함) */
	static final java.util.concurrent.atomic.AtomicReference<String> REPROCESS =
			new java.util.concurrent.atomic.AtomicReference<>("REOPENED");
	static final HttpServer INTERNAL = fakeInternalApis();

	static {
		POSTGRES.start();
		Flyway.configure()
				.dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
				.locations("filesystem:../../app/src/main/resources/db/migration")
				.load()
				.migrate();
	}

	/** Identity·Evaluation·Artwork·Blockchain Service 내부 API 대역. 키가 틀리면 401 */
	private static HttpServer fakeInternalApis() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/internal/v1/users/", exchange -> {
				long id = Long.parseLong(exchange.getRequestURI().getPath().replaceAll(".*/", ""));
				String wallet = id == ASKER ? ASKER_WALLET : MENTOR_WALLET;
				respond(exchange, 200, "{\"data\":{\"userId\":\"" + id + "\",\"status\":\""
						+ STATUS.getOrDefault(id, "ACTIVE") + "\",\"role\":\"USER\",\"walletAddress\":\"" + wallet + "\"}}");
			});
			server.createContext("/internal/v1/evaluation/mentor-candidates", exchange -> respond(exchange, 200,
					"{\"data\":{\"creatorIds\":[" + MENTOR + "]}}"));
			server.createContext("/internal/v1/evaluation/mentor-details:batch-get", exchange -> {
				String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				boolean badges = body.contains("\"badges\":true");
				respond(exchange, 200, "{\"data\":{\"items\":[{\"creatorId\":" + MENTOR + ",\"pickedByMe\":2,"
						+ "\"standings\":[{\"styleId\":\"7\",\"scoreMilli\":1250000,\"works\":3,\"tier\":\"GOLD\","
						+ "\"badges\":" + (badges ? "1" : "null") + "}],"
						+ "\"works\":[{\"artworkId\":55,\"title\":\"대표작\",\"objectKey\":\"thumb/55.png\","
						+ "\"styleId\":\"7\",\"ratingMilli\":1300000}]}]}}");
			});
			server.createContext("/internal/v1/artworks/summaries:batch-get", exchange -> respond(exchange, 200,
					"{\"data\":{\"items\":[{\"artworkId\":\"" + ARTWORK_ID + "\",\"imageObjectKey\":\"img/q.png\","
							+ "\"thumbObjectKey\":\"thumb/q.png\",\"width\":640,\"height\":480}]}}"));
			server.createContext("/internal/v1/receipts/", exchange -> respond(exchange, 200,
					"{\"data\":{\"status\":\"CONFIRMED\",\"requestId\":\"4242\",\"styleId\":7,\"price\":30,"
							+ "\"deadline\":\"0\"}}"));
			server.createContext("/internal/v1/mentorings/releases", exchange -> {
				if (exchange.getRequestURI().getPath().endsWith("/reprocess")) {
					String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
					String outcome = REPROCESS.get();
					if (outcome == null || !body.contains("\"operator\":\"admin:")) {
						respond(exchange, 503, "{\"code\":\"EXTERNAL_SERVICE_UNAVAILABLE\"}");
						return;
					}
					respond(exchange, 200, "{\"data\":{\"requestId\":\"mentoring:release:77\",\"outcome\":\"" + outcome
							+ "\",\"requestStatus\":\"" + ("NOT_FAILED".equals(outcome) ? "SUBMITTED" : "REJECTED")
							+ "\",\"chainStatus\":\""
							+ ("REOPENED".equals(outcome) ? "REQUESTED" : "RELEASED") + "\"}}");
					return;
				}
				RELEASES.incrementAndGet();
				respond(exchange, 200, "{\"data\":{\"requestId\":\"mentoring:release:1\",\"type\":\"MENTORING_RELEASE\","
						+ "\"status\":\"REQUESTED\",\"created\":true,\"confirmationCount\":0}}");
			});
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
		registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl() + "&currentSchema=mentoring");
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("IDENTITY_SERVICE_BASE_URL", () -> internal);
		registry.add("EVALUATION_SERVICE_BASE_URL", () -> internal);
		registry.add("ARTWORK_SERVICE_BASE_URL", () -> internal);
		registry.add("BLOCKCHAIN_SERVICE_BASE_URL", () -> internal);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	/**
	 * 회원 읽기 모델은 Identity 이벤트로 찬다. 멘토 목록·프로필은 Evaluation 조각을 붙이고, 요청은 Identity 정본과 체인 영수증을
	 * 확인한 뒤 선다. 요청함·대화의 작품은 Artwork 에 묻고, 답변하면 지급 의도가 Blockchain Service 로 간다. app 조립용 조각도
	 * 같은 표에서 나온다.
	 */
	@Test
	void findsAsksAnswersAndServesFragments() throws Exception {
		identityEvent(ASKER, "asker" + ASKER, ASKER_WALLET);
		identityEvent(MENTOR, "mentor" + MENTOR, MENTOR_WALLET);
		Cookie asker = accessCookie(ASKER);
		Cookie mentor = accessCookie(MENTOR);

		mockMvc.perform(get("/api/mentors").cookie(asker))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].userId").value(String.valueOf(MENTOR)))
				.andExpect(jsonPath("$.data.items[0].topTier").value("GOLD"))
				.andExpect(jsonPath("$.data.items[0].styleIds[0]").value("7"))
				.andExpect(jsonPath("$.data.items[0].works[0].thumbUrl").value(org.hamcrest.Matchers.containsString("thumb/55.png")))
				.andExpect(jsonPath("$.data.recommended[0].pickedByMe").value(2));
		mockMvc.perform(get("/api/mentors/{id}", MENTOR).cookie(asker))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.walletAddress").value(MENTOR_WALLET))
				.andExpect(jsonPath("$.data.credentials[0].badges").value(1))
				.andExpect(jsonPath("$.data.bestWorks[0].title").value("대표작"));

		String asked = mockMvc.perform(post("/api/mentorings").cookie(asker).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"mentorId\":\"" + MENTOR + "\",\"workId\":\"" + ARTWORK_ID + "\","
								+ "\"question\":\"구도를 봐 주세요\",\"txHash\":\"" + TX + "\"}"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		String threadId = asked.replaceAll(".*\"threadId\":\"([0-9]+)\".*", "$1");

		mockMvc.perform(get("/api/mentorings/inbox").cookie(mentor))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].asker.handle").value("asker" + ASKER))
				.andExpect(jsonPath("$.data.items[0].work.thumbUrl").value(org.hamcrest.Matchers.containsString("thumb/q.png")));
		mockMvc.perform(post("/api/mentorings/{id}/answer", threadId).cookie(mentor).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"왼쪽 여백을 줄여 보세요\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("ANSWERED"))
				.andExpect(jsonPath("$.data.work.width").value(640));
		assertThat(RELEASES.get()).isEqualTo(1);

		// app 조립용 조각 — 내 프로필의 요청·답변 수와 멘토 설정, 토큰 내역
		mockMvc.perform(get("/internal/v1/users/{id}/mentoring-profile", ASKER).header("X-Internal-Api-Key", KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.asked").value(1));
		mockMvc.perform(patch("/internal/v1/users/{id}/mentor-settings", MENTOR).header("X-Internal-Api-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON).content("{\"price\":45}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.price").value(45))
				.andExpect(jsonPath("$.data.answered").value(1));
		mockMvc.perform(get("/internal/v1/users/{id}/mentoring-wallet-entries?limit=10", ASKER)
						.header("X-Internal-Api-Key", KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.entries[0].reason").value("MENTORING_PAY"))
				.andExpect(jsonPath("$.data.spent").value(30));
		mockMvc.perform(get("/internal/v1/users/{id}/mentoring-profile", ASKER).header("X-Internal-Api-Key", "wrong"))
				.andExpect(status().isUnauthorized());
	}

	/** 정지된 계정은 이미 받은 토큰으로도 통과하지 못한다(6단계 정책 3). 이 서비스가 맡지 않은 경로는 열지 않는다 */
	@Test
	void refusesSuspendedAccountsAndForeignPaths() throws Exception {
		long suspended = 910_099L;
		STATUS.put(suspended, "SUSPENDED");
		mockMvc.perform(get("/api/mentors").cookie(accessCookie(suspended))).andExpect(status().isUnauthorized());
		STATUS.remove(suspended);

		Cookie cookie = accessCookie(910_098L);
		for (String path : List.of("/api/users/me", "/api/works", "/api/studio/models", "/internal/v1/users/1")) {
			int status = mockMvc.perform(get(path).cookie(cookie)).andReturn().getResponse().getStatus();
			assertThat(status).as(path).isIn(401, 403);
		}
		mockMvc.perform(get("/api/mentors")).andExpect(status().isUnauthorized());
	}

	/**
	 * 체인에서 실패로 끝난 지급의 운영 재처리(6단계 정책 9). ADMIN 만 부른다. Blockchain Service 가 체인 미지급을 확인해 다시 열면
	 * (REOPENED) 실패 표시를 지워 재확인 worker 가 새 시도의 결과를 받게 하고, 체인이 미지급이 아니면(INVESTIGATE) 아무것도 바꾸지
	 * 않는다. 체인을 읽지 못하면 503 이고 표시는 그대로다. 결과와 상관없이 누른 사람·사유를 감사 기록에 남긴다.
	 */
	@Test
	void reprocessesChainFailuresOnlyAfterTheChainCheck() throws Exception {
		long threadId = jdbc.sql("""
						INSERT INTO mentoring.mentoring_threads (asker_id, mentor_id, style_tag_id, question, price, status,
						                                          expires_at, answered_at, answer_text, escrow_request_id,
						                                          escrow_tx_hash, chain_failure_status, chain_failed_at)
						VALUES (910201, 910202, 7, '재처리', 30, 'ANSWERED', now() + interval '1 day', now(), '답',
						        77, :tx, 'REJECTED', now())
						RETURNING id
						""").param("tx", "0x" + "d4".repeat(32)).query(Long.class).single();
		Cookie admin = accessCookie(910_200L, "ADMIN");
		String reprocess = "/api/admin/mentorings/" + threadId + "/chain-failures/reprocess";

		mockMvc.perform(get("/api/admin/mentorings/chain-failures").cookie(accessCookie(910_203L)))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/admin/mentorings/chain-failures").cookie(admin))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[?(@.threadId == '" + threadId + "')].kind").value("RELEASE"));
		mockMvc.perform(post(reprocess).cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"\"}"))
				.andExpect(status().isBadRequest());

		// 체인을 읽지 못하면 503. 표시는 그대로다
		REPROCESS.set(null);
		mockMvc.perform(post(reprocess).cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"컨트랙트 가스 부족 해결\"}"))
				.andExpect(status().isServiceUnavailable());
		assertThat(failureOf(threadId)).isEqualTo("REJECTED");

		// 체인이 이미 지급됐다고 하면 바꾸지 않는다 — 조사 대상
		REPROCESS.set("INVESTIGATE");
		mockMvc.perform(post(reprocess).cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"컨트랙트 가스 부족 해결\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.outcome").value("INVESTIGATE"))
				.andExpect(jsonPath("$.data.chainStatus").value("RELEASED"));
		assertThat(failureOf(threadId)).isEqualTo("REJECTED");

		// 체인 미지급을 확인하고 다시 열었으면 표시를 지운다
		REPROCESS.set("REOPENED");
		mockMvc.perform(post(reprocess).cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"컨트랙트 가스 부족 해결\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.outcome").value("REOPENED"));
		assertThat(failureOf(threadId)).isNull();
		// 표시가 없는 건은 다시 누를 수 없다
		mockMvc.perform(post(reprocess).cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"두 번\"}"))
				.andExpect(status().isConflict());

		// Blockchain 은 다시 열었는데 응답이 늦어 여기서는 503 으로 끝났다 — 표시가 남아 있다. 다시 누르면 이미 열린 요청(NOT_FAILED,
		// 요청 상태 SUBMITTED)이 확인되고 표시를 지운다(reconciler 가 다시 판정한다)
		jdbc.sql("UPDATE mentoring.mentoring_threads SET chain_failure_status = 'REJECTED', chain_failed_at = now() WHERE id = :id")
				.param("id", threadId).update();
		REPROCESS.set("NOT_FAILED");
		mockMvc.perform(post(reprocess).cookie(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"응답 유실 뒤 확인\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.outcome").value("NOT_FAILED"))
				.andExpect(jsonPath("$.data.requestStatus").value("SUBMITTED"));
		assertThat(failureOf(threadId)).isNull();
		REPROCESS.set("REOPENED");

		assertThat(jdbc.sql("""
						SELECT string_agg(outcome || ':' || operator_id || ':' || reason, ',' ORDER BY id)
						  FROM mentoring.chain_reprocess_audits WHERE thread_id = :id
						""").param("id", threadId).query(String.class).single())
				.isEqualTo("UNAVAILABLE:910200:컨트랙트 가스 부족 해결,INVESTIGATE:910200:컨트랙트 가스 부족 해결,"
						+ "REOPENED:910200:컨트랙트 가스 부족 해결,NOT_FAILED:910200:응답 유실 뒤 확인");
	}

	private String failureOf(long threadId) {
		return jdbc.sql("SELECT chain_failure_status FROM mentoring.mentoring_threads WHERE id = :id")
				.param("id", threadId).query(String.class).optional().orElse(null);
	}

	private void identityEvent(long userId, String handle, String wallet) throws Exception {
		mockMvc.perform(post("/internal/v1/identity-events").header("X-Internal-Api-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"eventId":"identity:profile-changed:%1$d:1","eventType":"identity.profile-changed.v1",
								 "schemaVersion":1,"occurredAt":"2026-09-24T00:00:00Z","aggregateId":"%1$d","traceId":"t",
								 "payload":{"userId":"%1$d","nickname":"n%1$d","handle":"%2$s","profileImageKey":null,
								            "status":"ACTIVE","isMentor":false,"walletAddress":"%3$s","version":1,
								            "createdAt":"2026-09-01T00:00:00Z"}}
								""".formatted(userId, handle, wallet)))
				.andExpect(status().isOk());
		assertThat(jdbc.sql("SELECT handle FROM mentoring.member_profiles WHERE user_id = :id").param("id", userId)
				.query(String.class).single()).isEqualTo(handle);
	}

	private static Cookie accessCookie(long userId) {
		return accessCookie(userId, "USER");
	}

	private static Cookie accessCookie(long userId, String role) {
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
				.claim("role", role)
				.claim("status", "ACTIVE")
				.build();
		String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
				.getTokenValue();
		return new Cookie("AICC_ACCESS_TOKEN", token);
	}
}
