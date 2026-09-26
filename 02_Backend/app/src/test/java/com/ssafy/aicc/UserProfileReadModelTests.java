package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.sun.net.httpserver.HttpServer;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.outbox.ProfileEventRelayTestAccess;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * 사용자 읽기 모델(MSA 2b단계). Identity 가 {@code profile-changed} 를 outbox 에 남기고, relay 가 보내고,
 * app 수신부가 {@code user_profiles} 를 갱신한다.
 *
 * <p>relay 는 테스트 안의 가짜 수신 서버로 실제 HTTP 를 보낸다. 서버가 받은 본문을 그대로 app 수신부에 넣어
 * <b>보내는 쪽과 받는 쪽의 JSON 계약이 맞는지</b>까지 본다 — 두 쪽은 record 를 공유하지 않는다(§6.3 B2).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.identity.outbox.profile-relay-enabled=true",
		"aicc.identity.outbox.internal-api-key=profile-test-key",
		"AICC_SERVICE_INTERNAL_KEY=profile-test-key",
		"aicc.identity.outbox.fixed-delay=1h",
		"aicc.identity.outbox.retry-base-delay=1s",
		"aicc.identity.outbox.retry-max-delay=4s"
})
@AutoConfigureMockMvc
class UserProfileReadModelTests {

	private static final String KEY = "profile-test-key";
	private static final AtomicInteger RESPONSE_STATUS = new AtomicInteger(200);
	/** 오류일 때 돌려줄 본문. 공통 오류 모양의 code 로 영구 거절 여부를 가린다(PermanentRejections) */
	private static final java.util.concurrent.atomic.AtomicReference<String> RESPONSE_BODY =
			new java.util.concurrent.atomic.AtomicReference<>("{\"data\":{}}");
	private static final List<Map<String, String>> RECEIVED = new CopyOnWriteArrayList<>();
	private static final HttpServer SERVER = startServer();

	private static HttpServer startServer() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/internal/v1/identity-events", exchange -> {
				String body;
				try (InputStream in = exchange.getRequestBody()) {
					body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
				}
				RECEIVED.add(Map.of("body", body,
						"key", String.valueOf(exchange.getRequestHeaders().getFirst("X-Internal-Api-Key"))));
				byte[] response = RESPONSE_BODY.get().getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(RESPONSE_STATUS.get(), response.length);
				exchange.getResponseBody().write(response);
				exchange.close();
			});
			server.start();
			return server;
		} catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}

	@DynamicPropertySource
	static void consumer(DynamicPropertyRegistry registry) {
		registry.add("aicc.identity.outbox.profile-consumer-base-url",
				() -> "http://127.0.0.1:" + SERVER.getAddress().getPort());
	}

	@AfterAll
	static void stopServer() {
		SERVER.stop(0);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ApplicationContext context;

	private long userId;
	private String seedNickname;

	@BeforeEach
	void seed() {
		RECEIVED.clear();
		RESPONSE_STATUS.set(200);
		RESPONSE_BODY.set("{\"data\":{}}");
		// 다른 테스트가 남긴 이벤트가 relay 에 섞이지 않게 한다
		jdbc.sql("UPDATE identity_outbox SET status = 'DELIVERED', delivered_at = now(), next_attempt_at = NULL"
				+ " WHERE status = 'PENDING'").update();
		seedNickname = "rm-" + UUID.randomUUID().toString().substring(0, 6);
		userId = jdbc.sql("INSERT INTO users (nickname, handle) VALUES (:n, :h) RETURNING id")
				.param("n", seedNickname)
				.param("h", "rm" + UUID.randomUUID().toString().replace("-", "").substring(0, 10))
				.query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM identity_outbox WHERE aggregate_id = :id").param("id", Long.toString(userId)).update();
		jdbc.sql("DELETE FROM identity_event_inbox WHERE event_id LIKE :p").param("p", "identity:%:" + userId + "%").update();
		jdbc.sql("DELETE FROM user_profiles WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM artwork.creator_event_inbox WHERE event_id LIKE :p").param("p", "identity:%:" + userId + "%")
				.update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	/**
	 * 닉네임을 바꾸면 같은 app 안의 읽기 모델이 곧바로 바뀌고, relay 가 켜져 있으면 같은 이벤트가 실제 HTTP 로도
	 * 나간다. 그 본문을 받은 쪽은 이미 반영한 eventId 라 다시 바꾸지 않는다.
	 */
	@Test
	void carriesANicknameChangeIntoTheReadModel() throws Exception {
		String nickname = "새닉" + UUID.randomUUID().toString().substring(0, 4);
		rename(nickname);

		// 트리거가 아니라 로컬 반영으로 들어왔는지 inbox 로 확인한다
		assertThat(readModelNickname()).isEqualTo(nickname);
		assertThat(jdbc.sql("SELECT count(*) FROM identity_event_inbox WHERE event_id LIKE :p")
				.param("p", "identity:profile-changed:" + userId + ":%").query(Long.class).single()).isOne();
		// relay 가 켜져 있으면 다른 소비자를 위해 행을 닫지 않는다
		assertThat(outboxStatus()).isEqualTo("PENDING");

		ProfileEventRelayTestAccess.deliverPending(context);

		assertThat(RECEIVED).hasSize(1);
		assertThat(RECEIVED.get(0).get("key")).isEqualTo(KEY);
		String envelope = RECEIVED.get(0).get("body");
		assertThat(envelope).contains("\"eventType\":\"identity.profile-changed.v1\"").contains("\"schemaVersion\":1");
		assertThat(outboxStatus()).isEqualTo("DELIVERED");

		receive(envelope).andExpect(status().isOk()).andExpect(jsonPath("$.data.applied").value(false));
		assertThat(readModelNickname()).isEqualTo(nickname);
	}

	/** 늦게 도착한 옛 버전은 새 값을 덮지 않는다 */
	@Test
	void ignoresAnOlderSnapshotThatArrivesLate() throws Exception {
		receive(envelope("identity:profile-changed:" + userId + ":5", 5, "새값"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.applied").value(true));
		// 받기는 하지만(200, 보내는 쪽은 DELIVERED) 반영하지 않았다고 알린다
		receive(envelope("identity:profile-changed:" + userId + ":3", 3, "옛값"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.applied").value(false));

		assertThat(readModelNickname()).isEqualTo("새값");
		// identity-service 가 따로 떠 있어도 이 app 안의 창작자 읽기 모델(Artwork)도 같이 따라온다(3b 검증 🔴)
		assertThat(jdbc.sql("SELECT nickname FROM artwork.creator_profiles WHERE user_id = :id")
				.param("id", userId).query(String.class).single()).isEqualTo("새값");
		// Mentoring 회원 읽기 모델(V53)도 같은 싱크 목록으로 따라온다 — 빠지면 새 가입자가 멘토 목록·대화에서 사라진다
		assertThat(jdbc.sql("SELECT nickname FROM mentoring.member_profiles WHERE user_id = :id")
				.param("id", userId).query(String.class).single()).isEqualTo("새값");
		assertThat(jdbc.sql("SELECT count(*) FROM mentoring.member_event_inbox WHERE event_id = :e")
				.param("e", "identity:profile-changed:" + userId + ":5").query(Long.class).single()).isOne();
	}

	@Test
	void rejectsAWrongKeyAndABrokenContract() throws Exception {
		mockMvc.perform(post("/internal/v1/identity-events").header("X-Internal-Api-Key", "wrong")
						.contentType(MediaType.APPLICATION_JSON)
						.content(envelope("identity:profile-changed:" + userId + ":1", 1, "키틀림")))
				.andExpect(status().isUnauthorized());
		// aggregateId 와 payload.userId 가 다르다
		receive(envelope("identity:profile-changed:" + userId + ":1", 1, "어긋남")
				.replace("\"aggregateId\":\"" + userId + "\"", "\"aggregateId\":\"1\""))
				.andExpect(status().isBadRequest());
		receive(envelope("x:1", 1, "모르는종류").replace("identity.profile-changed.v1", "identity.deleted.v1"))
				.andExpect(status().isBadRequest());
		// 열 크기를 넘는 값은 DB 오류(500)가 아니라 400 이다 — 500 이면 보내는 쪽이 끝없이 다시 보낸다
		receive(envelope("identity:profile-changed:" + userId + ":2", 2, "긴".repeat(51)))
				.andExpect(status().isBadRequest());
		receive(envelope("identity:profile-changed:" + userId + ":2", 2, "핸들김")
				.replace("\"handle\":\"h" + userId + "\"", "\"handle\":\"" + "h".repeat(21) + "\""))
				.andExpect(status().isBadRequest());
		// 키가 없으면 본문이 깨져 있어도 401 이다. 본문은 키를 본 뒤에 해석한다
		mockMvc.perform(post("/internal/v1/identity-events")
						.contentType(MediaType.APPLICATION_JSON).content("{not json"))
				.andExpect(status().isUnauthorized());
		receive("{not json").andExpect(status().isBadRequest());
		// 거절된 이벤트는 읽기 모델을 바꾸지 않는다(테스트 DB 는 users 를 비춰 둔 값 그대로)
		assertThat(readModelNickname()).isEqualTo(seedNickname);
	}

	/** 받는 쪽이 400 VALIDATION_FAILED 면 다시 보내도 같다 — FAILED 로 멈춘다. 503 이면 다시 보낸다 */
	@Test
	void stopsOnPermanentRejectionAndRetriesOnOutage() throws Exception {
		// 오류 코드 없는 400(프록시 등)은 영구 거절로 보지 않는다 — 다시 보낸다
		rename("무코드" + UUID.randomUUID().toString().substring(0, 3));
		RESPONSE_STATUS.set(400);
		RESPONSE_BODY.set("{\"data\":{}}");
		ProfileEventRelayTestAccess.deliverPending(context);
		assertThat(outboxStatus()).isEqualTo("PENDING");
		RESPONSE_STATUS.set(200);
		jdbc.sql("UPDATE identity_profile_deliveries SET next_attempt_at = now() - interval '1 second'"
				+ " WHERE status = 'PENDING'").update();
		ProfileEventRelayTestAccess.deliverPending(context);
		assertThat(outboxStatus()).isEqualTo("DELIVERED");

		rename("거절" + UUID.randomUUID().toString().substring(0, 4));
		RESPONSE_STATUS.set(400);
		RESPONSE_BODY.set("{\"code\":\"VALIDATION_FAILED\",\"message\":\"invalid identity event\"}");
		ProfileEventRelayTestAccess.deliverPending(context);
		assertThat(outboxStatus()).isEqualTo("FAILED");

		rename("장애" + UUID.randomUUID().toString().substring(0, 4));
		RESPONSE_STATUS.set(503);
		RESPONSE_BODY.set("{\"data\":{}}");
		ProfileEventRelayTestAccess.deliverPending(context);
		// 재시도 상태는 수신처별로 적힌다(V39). outbox 행은 끝날 때까지 PENDING 이다
		Map<String, Object> retrying = jdbc.sql("SELECT d.status, d.delivery_attempts, d.next_attempt_at > now() AS later"
						+ " FROM identity_profile_deliveries d JOIN identity_outbox o ON o.id = d.outbox_id"
						+ " WHERE o.aggregate_id = :id AND o.status = 'PENDING' AND d.consumer = 'app'")
				.param("id", Long.toString(userId)).query().singleRow();
		assertThat(retrying.get("delivery_attempts")).isEqualTo(1);
		assertThat(retrying.get("later")).isEqualTo(true);
	}

	/** 지갑 연결도 스냅샷에 실린다 — 멘토링처럼 지갑을 보여야 하는 읽기 모델이 쓴다 */
	@Test
	void carriesTheWalletAfterLinking() throws Exception {
		String wallet = "0x" + "4".repeat(39) + "7";
		mockMvc.perform(patch("/api/users/me/wallet").with(csrf()).with(authentication(actor()))
						.contentType(MediaType.APPLICATION_JSON).content("{\"walletAddress\":\"" + wallet + "\"}"))
				.andExpect(status().isNoContent());

		String payload = jdbc.sql("SELECT payload FROM identity_outbox WHERE aggregate_id = :id"
						+ " AND event_type = 'identity.profile-changed.v1'")
				.param("id", Long.toString(userId)).query(String.class).single();
		assertThat(payload).contains("\"walletAddress\":\"" + wallet + "\"");
	}

	// ── 거들기 ──────────────────────────────────────────────

	private void rename(String nickname) throws Exception {
		mockMvc.perform(patch("/api/users/me").with(csrf()).with(authentication(actor()))
						.contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"" + nickname + "\"}"))
				.andExpect(status().isOk());
	}

	private org.springframework.test.web.servlet.ResultActions receive(String envelope) throws Exception {
		return mockMvc.perform(post("/internal/v1/identity-events").header("X-Internal-Api-Key", KEY)
				.contentType(MediaType.APPLICATION_JSON).content(envelope));
	}

	private String envelope(String eventId, long version, String nickname) {
		return """
				{"eventId":"%s","eventType":"identity.profile-changed.v1","schemaVersion":1,
				 "occurredAt":"2026-09-23T12:00:00Z","aggregateId":"%d","traceId":"t",
				 "payload":{"userId":"%d","nickname":"%s","handle":"h%d","profileImageKey":null,"status":"ACTIVE",
				            "isMentor":false,"walletAddress":null,"version":%d,"createdAt":"2026-09-01T00:00:00Z"}}
				""".formatted(eventId, userId, userId, nickname, userId, version);
	}

	private String outboxStatus() {
		return jdbc.sql("SELECT status FROM identity_outbox WHERE aggregate_id = :id ORDER BY id DESC LIMIT 1")
				.param("id", Long.toString(userId)).query(String.class).single();
	}

	private String readModelNickname() {
		return jdbc.sql("SELECT nickname FROM user_profiles WHERE user_id = :id")
				.param("id", userId).query(String.class).optional().orElse(null);
	}

	private UsernamePasswordAuthenticationToken actor() {
		TokenSubject subject = new TokenSubject(userId, UserRole.USER, UserStatus.ACTIVE);
		return new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
