package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import javax.crypto.spec.SecretKeySpec;

import jakarta.servlet.http.Cookie;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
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
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.sun.net.httpserver.HttpServer;

/**
 * evaluation-service 가 혼자 떠서 투표·랭킹·작품 Rating 을 답하는가(MSA 4단계). 테스트 DB 에는 app 의 migration 을 그대로
 * 적용하고(전환기 정본), 서비스는 evaluation schema 만 본다. 작품·회원은 읽기 모델에만 있고, 화풍 목록은 가짜 Artwork
 * 서버가 준다. Blockchain·Admin 은 닿지 않는 주소다.
 */
@AutoConfigureMockMvc
@SpringBootTest(properties = {
		"AICC_SERVICE_INTERNAL_KEY=evaluation-service-key",
		"JWT_SECRET_BASE64=" + EvaluationServiceHttpTests.SECRET,
		"CSRF_COOKIE_SECURE=false",
		"REDIS_PASSWORD=",
		"MINIO_PUBLIC_ENDPOINT=http://127.0.0.1:9000",
		"MINIO_ACCESS_KEY=test",
		"MINIO_SECRET_KEY=test-secret",
		"MINIO_BUCKET=test",
		"BLOCKCHAIN_SERVICE_BASE_URL=http://127.0.0.1:1",
		"REWARD_DISPATCH_ENABLED=false"
})
class EvaluationServiceHttpTests {

	static final String SECRET = "ZXZhbHVhdGlvbi1zZXJ2aWNlLXRlc3Qtc2VjcmV0LTMyYnl0ZXMhIQ==";
	private static final String KEY = "evaluation-service-key";

	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
	static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
			.withExposedPorts(6379);
	static final HttpServer ARTWORK = fakeArtwork();
	/** 가짜 Identity 가 답할 계정 상태. {@code UNREACHABLE} 이면 500 을 준다(Identity 장애) */
	static final java.util.concurrent.atomic.AtomicReference<String> ACCOUNT_STATUS =
			new java.util.concurrent.atomic.AtomicReference<>("ACTIVE");
	static long styleId;

	static {
		POSTGRES.start();
		REDIS.start();
		Flyway.configure()
				.dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
				.locations("filesystem:../../app/src/main/resources/db/migration")
				.load()
				.migrate();
		// 서비스는 기동할 때 화풍 목록을 받아 둔다. 가짜 Artwork 가 그때부터 진짜 화풍 번호를 주게 여기서 정한다
		try (java.sql.Connection connection = java.sql.DriverManager.getConnection(
				POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
				java.sql.ResultSet rows = connection.createStatement().executeQuery(
						"SELECT id FROM artwork.tags WHERE category = 'STYLE' AND active ORDER BY id LIMIT 1")) {
			rows.next();
			styleId = rows.getLong(1);
		} catch (java.sql.SQLException exception) {
			throw new IllegalStateException(exception);
		}
	}

	/** 활성 화풍 목록만 주는 Artwork 내부 API. 첫 STYLE 태그 하나를 돌려준다 */
	private static HttpServer fakeArtwork() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			// 가짜 Identity: 계정 상태(요청마다 확인, 6단계 정책 3)와 보상 자격
			server.createContext("/internal/v1/users/", exchange -> {
				String path = exchange.getRequestURI().getPath();
				String status = ACCOUNT_STATUS.get();
				int code = "UNREACHABLE".equals(status) ? 500 : 200;
				byte[] body = (code == 500 ? "{\"code\":\"INTERNAL_SERVER_ERROR\"}"
						: path.endsWith("/reward-eligibility") ? "{\"data\":{\"rewardBlocked\":false}}"
						: "{\"data\":{\"userId\":\"1\",\"status\":\"" + status + "\",\"role\":\"USER\"}}")
						.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(code, body.length);
				exchange.getResponseBody().write(body);
				exchange.close();
			});
			server.createContext("/internal/v1/artworks/styles", exchange -> {
				boolean authorized = KEY.equals(exchange.getRequestHeaders().getFirst("X-Internal-Api-Key"));
				byte[] body = (authorized
						? "{\"data\":{\"items\":[{\"id\":" + styleId + ",\"code\":\"style-1\",\"displayName\":\"화풍\"}]}}"
						: "{\"code\":\"UNAUTHENTICATED\"}").getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(authorized ? 200 : 401, body.length);
				exchange.getResponseBody().write(body);
				exchange.close();
			});
			server.start();
			return server;
		} catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}

	@DynamicPropertySource
	static void infrastructure(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl() + "&currentSchema=evaluation");
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("REDIS_HOST", REDIS::getHost);
		registry.add("REDIS_PORT", () -> REDIS.getMappedPort(6379));
		registry.add("ARTWORK_SERVICE_BASE_URL", () -> "http://127.0.0.1:" + ARTWORK.getAddress().getPort());
		registry.add("IDENTITY_SERVICE_BASE_URL", () -> "http://127.0.0.1:" + ARTWORK.getAddress().getPort());
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long creatorId;
	private long voterId;
	private long artworkId;

	@BeforeEach
	void seed() {
		creatorId = member("작가");
		voterId = member("투표자");
		artworkId = Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000_000L) + 1_000_000;
		jdbc.sql("""
				INSERT INTO candidate_artworks (artwork_id, creator_id, status, hidden, primary_style_id, title,
				                                image_object_key, width, height, created_at, version)
				VALUES (:id, :creator, 'ACTIVE', false, :style, '서비스 작품', 'works/svc/a.png', 1024, 1024, now(), 1)
				""").param("id", artworkId).param("creator", creatorId).param("style", styleId).update();
		jdbc.sql("""
				INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses, comparison_count, algorithm_version)
				VALUES (:id, 1250000, 15, 10, 25, 'elo-test')
				""").param("id", artworkId).update();
	}

	/** 작품 Rating·작품 랭킹이 읽기 모델과 evaluation 표만으로 뜬다 */
	@Test
	void servesRatingsAndRankingsFromItsOwnSchema() throws Exception {
		mockMvc.perform(get("/api/works/{id}/rating", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.rating").value(1250));
		String ranking = mockMvc.perform(get("/api/rankings/works").param("style", Long.toString(styleId))
						.param("limit", "50"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		assertThat(ranking).contains(Long.toString(artworkId)).contains("서비스 작품").contains("작가");
	}

	/** 투표 가능 여부는 로그인이 필요하고, 화풍 목록은 Artwork 에서 받는다 */
	@Test
	void answersPlayAvailabilityForSignedInMembers() throws Exception {
		mockMvc.perform(get("/api/play/availability")).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/play/availability").cookie(accessCookie(voterId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[0].styleId").value(Long.toString(styleId)));
	}

	/**
	 * 계정 정지는 기존 토큰에도 즉시 적용된다(6단계 정책 3). 같은 토큰이 정지 직후 401 이고, Identity 를 확인할 수 없으면 인증이
	 * 필요한 요청은 503, 공개 경로는 그대로 열린다. 복구하면 다시 통과한다.
	 */
	@Test
	void appliesTheAccountStatusToAnExistingToken() throws Exception {
		Cookie token = accessCookie(voterId);
		try {
			mockMvc.perform(get("/api/play/availability").cookie(token)).andExpect(status().isOk());
			ACCOUNT_STATUS.set("SUSPENDED");
			mockMvc.perform(get("/api/play/availability").cookie(token)).andExpect(status().isUnauthorized());
			ACCOUNT_STATUS.set("WITHDRAWN");
			mockMvc.perform(get("/api/play/availability").cookie(token)).andExpect(status().isUnauthorized());
			ACCOUNT_STATUS.set("UNREACHABLE");
			mockMvc.perform(get("/api/play/availability").cookie(token))
					.andExpect(status().isServiceUnavailable())
					.andExpect(jsonPath("$.code").value("EXTERNAL_SERVICE_UNAVAILABLE"));
			mockMvc.perform(get("/api/rankings/works").param("style", Long.toString(styleId)).cookie(token))
					.andExpect(status().isOk());
		} finally {
			ACCOUNT_STATUS.set("ACTIVE");
		}
		mockMvc.perform(get("/api/play/availability").cookie(token)).andExpect(status().isOk());
	}

	/** 이 서비스 몫이 아닌 경로는 답하지 않는다 */
	@Test
	void refusesPathsItDoesNotOwn() throws Exception {
		for (String path : List.of("/api/users/me", "/api/works", "/api/works/1", "/api/studio/models")) {
			int status = mockMvc.perform(get(path).cookie(accessCookie(voterId))).andReturn().getResponse().getStatus();
			assertThat(status).as(path).isIn(401, 403);
		}
	}

	/** 작품·Identity 이벤트가 읽기 모델을 바꾼다. 키 없으면 거절 */
	@Test
	void keepsReadModelsFromEvents() throws Exception {
		String artworkEvent = """
				{"eventId":"artwork:%d:2","eventType":"artwork.visibility-changed.v1","schemaVersion":1,
				 "occurredAt":"2026-09-24T00:00:00Z","aggregateId":"%d","traceId":"t",
				 "payload":{"artworkId":"%d","creatorId":"%d","status":"ACTIVE","hidden":true,"primaryStyleId":"%d",
				            "title":"숨김","hashtags":[],"hashtagCodes":[],"version":2,"deleted":false}}
				""".formatted(artworkId, artworkId, artworkId, creatorId, styleId);
		mockMvc.perform(post("/internal/v1/artwork-events").contentType(MediaType.APPLICATION_JSON).content(artworkEvent))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post("/internal/v1/artwork-events").header("X-Internal-Api-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON).content(artworkEvent))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.applied").value(true));
		assertThat(jdbc.sql("SELECT hidden FROM candidate_artworks WHERE artwork_id = :id").param("id", artworkId)
				.query(Boolean.class).single()).isTrue();

		String identityEvent = """
				{"eventId":"identity:profile-changed:%d:9","eventType":"identity.profile-changed.v1","schemaVersion":1,
				 "occurredAt":"2026-09-24T00:00:00Z","aggregateId":"%d","traceId":"t",
				 "payload":{"userId":"%d","nickname":"새이름","handle":"h","profileImageKey":null,"status":"ACTIVE",
				            "isMentor":false,"walletAddress":"0x%s","version":9,"createdAt":"2026-09-01T00:00:00Z"}}
				""".formatted(creatorId, creatorId, creatorId, "1".repeat(40));
		mockMvc.perform(post("/internal/v1/identity-events").header("X-Internal-Api-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON).content(identityEvent))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.applied").value(true));
		assertThat(jdbc.sql("SELECT nickname FROM member_profiles WHERE user_id = :id").param("id", creatorId)
				.query(String.class).single()).isEqualTo("새이름");
	}

	/** artwork-service 가 부르는 Rating 내부 API 를 답한다 */
	@Test
	void answersTheArtworkRatingInternalApi() throws Exception {
		mockMvc.perform(get("/internal/v1/evaluation/artworks/{id}/rating", artworkId).header("X-Internal-Api-Key", KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.summary.rating").value(1250))
				.andExpect(jsonPath("$.data.hasAnyMatch").value(true));
		mockMvc.perform(get("/internal/v1/evaluation/artworks/{id}/rating", artworkId))
				.andExpect(status().isUnauthorized());
	}

	private long member(String nickname) {
		long id = Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000_000L) + 1_000_000;
		jdbc.sql("""
				INSERT INTO member_profiles (user_id, nickname, status, is_mentor, version)
				VALUES (:id, :nickname, 'ACTIVE', false, 1)
				""").param("id", id).param("nickname", nickname + id % 1000).update();
		return id;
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
