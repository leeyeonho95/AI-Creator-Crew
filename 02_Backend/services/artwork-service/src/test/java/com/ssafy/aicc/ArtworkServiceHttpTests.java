package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * artwork-service 가 혼자 떠서 작품 경로를 답하는가(MSA 3b). 테스트 DB 에는 app 의 migration 을 그대로 적용하고
 * (전환기 정본), 서비스는 artwork schema 만 본다. Rating 을 읽는 Evaluation 은 닿지 않는 주소다 — 작품 화면이
 * 그래도 뜨는지, 목록처럼 대신 줄 값이 없는 곳은 503 인지 본다.
 */
@AutoConfigureMockMvc
@SpringBootTest(properties = {
		"AICC_SERVICE_INTERNAL_KEY=artwork-service-key",
		"EVALUATION_SERVICE_BASE_URL=http://127.0.0.1:1",
		"JWT_SECRET_BASE64=" + ArtworkServiceHttpTests.SECRET,
		"CSRF_COOKIE_SECURE=false",
		"REDIS_HOST=127.0.0.1",
		"REDIS_PASSWORD=",
		"MINIO_INTERNAL_ENDPOINT=http://127.0.0.1:1",
		"MINIO_PUBLIC_ENDPOINT=http://127.0.0.1:1",
		"MINIO_ACCESS_KEY=test",
		"MINIO_SECRET_KEY=test-secret",
		"MINIO_BUCKET=test"
})
class ArtworkServiceHttpTests {

	static final String SECRET = "YXJ0d29yay1zZXJ2aWNlLXRlc3Qtc2VjcmV0LTMyLWJ5dGVzISE=";
	private static final String KEY = "artwork-service-key";

	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
	/** 가짜 Identity — 계정 상태를 요청마다 확인한다(6단계 정책 3). 테스트 사용자는 모두 활동 중이다 */
	static final com.sun.net.httpserver.HttpServer IDENTITY = fakeIdentity();

	private static com.sun.net.httpserver.HttpServer fakeIdentity() {
		try {
			com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
					new java.net.InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/internal/v1/users/", exchange -> {
				byte[] body = "{\"data\":{\"userId\":\"1\",\"status\":\"ACTIVE\",\"role\":\"USER\"}}"
						.getBytes(java.nio.charset.StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, body.length);
				exchange.getResponseBody().write(body);
				exchange.close();
			});
			server.start();
			return server;
		} catch (java.io.IOException exception) {
			throw new IllegalStateException(exception);
		}
	}

	static {
		POSTGRES.start();
		// 전환기에는 app 이 artwork schema 의 migration 정본이다. 같은 파일을 그대로 적용한다
		Flyway.configure()
				.dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
				.locations("filesystem:../../app/src/main/resources/db/migration")
				.load()
				.migrate();
	}

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl() + "&currentSchema=artwork");
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("IDENTITY_SERVICE_BASE_URL", () -> "http://127.0.0.1:" + IDENTITY.getAddress().getPort());
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long creatorId;
	private long artworkId;

	@BeforeEach
	void seed() {
		creatorId = Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000_000L) + 1;
		jdbc.sql("""
				INSERT INTO creator_profiles (user_id, nickname, status, is_mentor, version)
				VALUES (:id, :nickname, 'ACTIVE', false, 1)
				""").param("id", creatorId).param("nickname", "작가" + creatorId % 1000).update();
		artworkId = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, status, origin, hidden, image_object_key, image_content_type, image_size_bytes,
				    image_width, image_height, image_sha256_hash, upload_expires_at, upload_completed_at)
				VALUES (:creatorId, '서비스 작품', 'ACTIVE', 'UPLOADED', false, :key, 'image/png', 1048576, 1024, 1024,
				        :hash, now() + interval '15 minutes', now())
				RETURNING id
				""")
				.param("creatorId", creatorId)
				.param("key", "works/svc/" + UUID.randomUUID() + ".png")
				.param("hash", (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", ""))
				.query(Long.class).single();
		long styleId = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' AND active = true ORDER BY id LIMIT 1")
				.query(Long.class).single();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source) VALUES (:a, :t, true, 'USER')")
				.param("a", artworkId).param("t", styleId).update();
	}

	/** 갤러리·상세가 artwork schema 와 창작자 읽기 모델만으로 뜬다. Rating 은 못 읽어도 상세는 200 */
	@Test
	void servesTheGalleryAndDetailFromItsOwnSchema() throws Exception {
		mockMvc.perform(get("/api/works").param("size", "50"))
				.andExpect(status().isOk());
		String gallery = mockMvc.perform(get("/api/works").param("size", "50")).andReturn().getResponse()
				.getContentAsString();
		assertThat(gallery).contains("서비스 작품").contains("작가" + creatorId % 1000);

		mockMvc.perform(get("/api/works/{id}", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.title").value("서비스 작품"));
	}

	/** 로그인은 Identity 가 발급한 Access Token 쿠키로 한다. 비활성 토큰·위조 토큰은 인증되지 않는다 */
	@Test
	void authenticatesWithTheSharedAccessTokenCookie() throws Exception {
		mockMvc.perform(get("/api/users/me/works")).andExpect(status().isUnauthorized());
		// 인증은 통과하고, 목록을 채울 Evaluation 이 없어 503 이다
		mockMvc.perform(get("/api/users/me/works").cookie(accessCookie(creatorId, "ACTIVE", SECRET)))
				.andExpect(status().isServiceUnavailable());
		mockMvc.perform(get("/api/users/me/works").cookie(accessCookie(creatorId, "SUSPENDED", SECRET)))
				.andExpect(status().isUnauthorized());
		String forged = Base64.getEncoder().encodeToString("forged-secret-forged-secret-forged!!".getBytes());
		mockMvc.perform(get("/api/users/me/works").cookie(accessCookie(creatorId, "ACTIVE", forged)))
				.andExpect(status().isUnauthorized());
	}

	/** 쓰기는 CSRF 를 요구하고, 이 서비스 몫이 아닌 경로는 답하지 않는다 */
	@Test
	void guardsWritesAndRefusesPathsItDoesNotOwn() throws Exception {
		mockMvc.perform(post("/api/works").cookie(accessCookie(creatorId, "ACTIVE", SECRET))
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isForbidden());
		// 작품 출처·프롬프트 구매 보고는 결정 #36 으로 이 서비스 몫이 됐다. 리포트는 아직 app 몫이다
		for (String path : List.of("/api/users/1", "/api/rankings/works", "/api/users/me/works/1/report")) {
			int status = mockMvc.perform(get(path).cookie(accessCookie(creatorId, "ACTIVE", SECRET)))
					.andReturn().getResponse().getStatus();
			assertThat(status).as(path).isIn(401, 403);
		}
		mockMvc.perform(post("/api/works/{id}/prompt-unlock", artworkId)
						.cookie(accessCookie(creatorId, "ACTIVE", SECRET)))
				.andExpect(status().isForbidden());
		mockMvc.perform(patch("/api/users/me").cookie(accessCookie(creatorId, "ACTIVE", SECRET)))
				.andExpect(status().isForbidden());
	}

	/** 관리자 작품 검수는 Artwork 가 답한다(결정 #34). 창작자 handle 은 Artwork 의 창작자 읽기 모델에서 온다 */
	@Test
	void servesTheAdminReviewQueue() throws Exception {
		mockMvc.perform(get("/api/admin/works").param("tab", "done").cookie(accessCookie(creatorId, "ACTIVE", SECRET, "ADMIN")))
				.andExpect(status().isOk());
		mockMvc.perform(get("/api/admin/works").cookie(accessCookie(creatorId, "ACTIVE", SECRET)))
				.andExpect(status().isForbidden());
	}

	/** Identity 이벤트로 창작자 읽기 모델이 바뀐다. 키가 없으면 거절, 옛 버전은 덮지 않는다 */
	@Test
	void keepsTheCreatorReadModelFromIdentityEvents() throws Exception {
		mockMvc.perform(post("/internal/v1/identity-events").contentType(MediaType.APPLICATION_JSON)
						.content(envelope(3, "새이름")))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post("/internal/v1/identity-events").header("X-Internal-Api-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON).content(envelope(3, "새이름")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.applied").value(true));
		mockMvc.perform(post("/internal/v1/identity-events").header("X-Internal-Api-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON).content(envelope(2, "옛이름")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.applied").value(false));
		mockMvc.perform(post("/internal/v1/identity-events").header("X-Internal-Api-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON).content(envelope(4, "긴".repeat(51))))
				.andExpect(status().isBadRequest());

		assertThat(jdbc.sql("SELECT nickname FROM creator_profiles WHERE user_id = :id").param("id", creatorId)
				.query(String.class).single()).isEqualTo("새이름");
		mockMvc.perform(get("/api/works/{id}", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.creator.nickname").value("새이름"));
	}

	@Test
	void answersTheArtworkSummaryInternally() throws Exception {
		mockMvc.perform(get("/internal/v1/artworks/{id}/summary", artworkId).header("X-Internal-Api-Key", KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.creatorId").value(Long.toString(creatorId)));
		mockMvc.perform(get("/internal/v1/artworks/{id}/summary", artworkId)).andExpect(status().isUnauthorized());
	}

	private String envelope(long version, String nickname) {
		return """
				{"eventId":"identity:profile-changed:%d:%d","eventType":"identity.profile-changed.v1","schemaVersion":1,
				 "occurredAt":"2026-09-23T12:00:00Z","aggregateId":"%d","traceId":"t",
				 "payload":{"userId":"%d","nickname":"%s","handle":"h","profileImageKey":null,"status":"ACTIVE",
				            "isMentor":false,"walletAddress":null,"version":%d,"createdAt":"2026-09-01T00:00:00Z"}}
				""".formatted(creatorId, version, creatorId, creatorId, nickname, version);
	}

	private static Cookie accessCookie(long userId, String userStatus, String secretBase64) {
		return accessCookie(userId, userStatus, secretBase64, "USER");
	}

	private static Cookie accessCookie(long userId, String userStatus, String secretBase64, String role) {
		NimbusJwtEncoder encoder = NimbusJwtEncoder.withSecretKey(
				new SecretKeySpec(Base64.getDecoder().decode(secretBase64), "HmacSHA256"))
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
				.claim("status", userStatus)
				.build();
		String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
				.getTokenValue();
		return new Cookie("AICC_ACCESS_TOKEN", token);
	}
}
