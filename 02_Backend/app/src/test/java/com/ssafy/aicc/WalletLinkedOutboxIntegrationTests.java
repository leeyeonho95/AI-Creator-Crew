package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.outbox.WalletLinkedRelayTestAccess;
import com.ssafy.aicc.identity.repository.UserRepository;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.token.TokenSubject;
import com.sun.net.httpserver.HttpServer;

import jakarta.servlet.http.Cookie;

/**
 * 지갑 연결 가입 보상의 outbox 전달(features/identity/msa-identity-service.md §6.3 B3).
 *
 * <p>테스트 안에 가짜 Blockchain Service(HTTP 서버)를 띄워 응답을 바꿔 가며 본다. 이 회귀가 깨지면
 * 가입 보상이 조용히 사라지거나(기록 누락), 같은 지갑에 두 번 요청되거나, 거절된 요청을 끝없이
 * 다시 보낸다.
 */
@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
@SpringBootTest(properties = {
		"aicc.identity.outbox.relay-enabled=true",
		"aicc.identity.outbox.internal-api-key=test-internal-key",
		"aicc.identity.outbox.fixed-delay=1h",
		"aicc.identity.outbox.retry-base-delay=1s",
		"aicc.identity.outbox.retry-max-delay=4s"
})
class WalletLinkedOutboxIntegrationTests {

	private static final AtomicInteger RESPONSE_STATUS = new AtomicInteger(202);
	/** 오류일 때 돌려줄 본문. 공통 오류 모양의 code 로 영구 거절 여부를 가린다 */
	private static final java.util.concurrent.atomic.AtomicReference<String> RESPONSE_BODY =
			new java.util.concurrent.atomic.AtomicReference<>("{\"data\":{}}");
	private static final List<Map<String, String>> RECEIVED = new CopyOnWriteArrayList<>();
	private static final HttpServer SERVER = startServer();

	private static HttpServer startServer() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/internal/v1/rewards/signup", exchange -> {
				String body;
				try (InputStream in = exchange.getRequestBody()) {
					body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
				}
				RECEIVED.add(Map.of(
						"body", body,
						"key", String.valueOf(exchange.getRequestHeaders().getFirst("X-Internal-Api-Key")),
						"trace", String.valueOf(exchange.getRequestHeaders().getFirst("X-Trace-Id"))));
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
	static void blockchainService(DynamicPropertyRegistry registry) {
		registry.add("aicc.identity.outbox.blockchain-base-url",
				() -> "http://127.0.0.1:" + SERVER.getAddress().getPort());
	}

	@AfterAll
	static void stopServer() {
		SERVER.stop(0);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtAuthTokenService tokens;

	@Autowired
	private ApplicationContext context;

	@Autowired
	private UserRepository users;

	@Autowired
	private JdbcTemplate jdbc;

	@AfterEach
	void clean() {
		jdbc.update("DELETE FROM identity_outbox");
		users.deleteAll();
		RECEIVED.clear();
		RESPONSE_STATUS.set(202);
		RESPONSE_BODY.set("{\"data\":{}}");
	}

	private long linkNewUser(String nickname, String wallet) {
		User user = users.saveAndFlush(User.create(nickname, Instant.now()));
		linkWallet(user, wallet);
		return user.getId();
	}

	/** 실제 API 로 연결한다. 지갑 연결 컨트롤러가 identity 모듈로 옮겨진 뒤에도 같은 경로여야 한다 */
	private void linkWallet(User user, String wallet) {
		String accessToken = tokens.issue(
				new TokenSubject(user.getId(), user.getRole(), user.getStatus()), false).accessToken();
		try {
			mockMvc.perform(patch("/api/users/me/wallet").with(csrf())
						.cookie(new Cookie("AICC_ACCESS_TOKEN", accessToken))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"walletAddress\":\"" + wallet + "\"}"))
					.andExpect(status().isNoContent());
		} catch (Exception exception) {
			throw new IllegalStateException(exception);
		}
	}

	private Map<String, Object> row(long userId) {
		// 지갑 연결은 profile-changed 도 남긴다(사용자 읽기 모델용). 여기서는 가입 보상 이벤트만 본다
		return jdbc.queryForMap("SELECT * FROM identity_outbox WHERE aggregate_id = ? AND event_type = ?",
				Long.toString(userId), "identity.wallet-linked.v1");
	}

	private void makeDue(long userId) {
		jdbc.update("UPDATE identity_outbox SET next_attempt_at = now() - interval '1 second' WHERE aggregate_id = ?",
				Long.toString(userId));
	}

	@Test
	void walletLinkWritesEventAndRelayDeliversOnce() {
		long userId = linkNewUser("지갑연결", "0xAbCdEf0000000000000000000000000000000001");

		Map<String, Object> pending = row(userId);
		assertThat(pending.get("status")).isEqualTo("PENDING");
		assertThat(pending.get("event_id")).isEqualTo("identity:wallet-linked:" + userId);
		assertThat(pending.get("event_type")).isEqualTo("identity.wallet-linked.v1");
		assertThat((String) pending.get("payload"))
				.contains("\"walletAddress\":\"0xabcdef0000000000000000000000000000000001\"");
		assertThat(RECEIVED).as("지갑 연결 요청 안에서는 보상을 직접 부르지 않는다").isEmpty();

		WalletLinkedRelayTestAccess.deliverPending(context);

		assertThat(row(userId).get("status")).isEqualTo("DELIVERED");
		assertThat(RECEIVED).hasSize(1);
		assertThat(RECEIVED.get(0).get("body"))
				.contains("\"userId\":" + userId)
				.contains("\"walletAddress\":\"0xabcdef0000000000000000000000000000000001\"");
		assertThat(RECEIVED.get(0).get("key")).isEqualTo("test-internal-key");
		assertThat(RECEIVED.get(0).get("trace")).isNotBlank();

		// 같은 지갑 재연결은 이벤트를 다시 쓰지 않는다 (가입 보상 1 + 읽기 모델용 profile-changed 1 그대로)
		linkWallet(users.findById(userId).orElseThrow(), "0xabcdef0000000000000000000000000000000001");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_outbox", Long.class)).isEqualTo(2);
		WalletLinkedRelayTestAccess.deliverPending(context);
		assertThat(RECEIVED).hasSize(1);
	}

	@Test
	void serverErrorIsRetriedWithBackoffThenDelivered() {
		long userId = linkNewUser("재시도", "0x0000000000000000000000000000000000000002");

		RESPONSE_STATUS.set(500);
		WalletLinkedRelayTestAccess.deliverPending(context);
		Map<String, Object> retrying = row(userId);
		assertThat(retrying.get("status")).isEqualTo("PENDING");
		assertThat(retrying.get("delivery_attempts")).isEqualTo(1);
		assertThat(retrying.get("last_error")).isEqualTo("HTTP 500");

		// 아직 재시도 시각 전이면 보내지 않는다
		WalletLinkedRelayTestAccess.deliverPending(context);
		assertThat(RECEIVED).hasSize(1);

		RESPONSE_STATUS.set(200);
		makeDue(userId);
		WalletLinkedRelayTestAccess.deliverPending(context);
		assertThat(row(userId).get("status")).isEqualTo("DELIVERED");
		assertThat(row(userId).get("delivery_attempts")).isEqualTo(2);
	}

	@Test
	void conflictStopsRetrying() {
		long userId = linkNewUser("충돌", "0x0000000000000000000000000000000000000003");

		RESPONSE_STATUS.set(409);
		RESPONSE_BODY.set("{\"code\":\"IDEMPOTENCY_CONFLICT\",\"message\":\"x\",\"traceId\":\"t\",\"fields\":[],\"details\":null}");
		WalletLinkedRelayTestAccess.deliverPending(context);
		Map<String, Object> failed = row(userId);
		assertThat(failed.get("status")).isEqualTo("FAILED");
		assertThat(failed.get("last_error")).isEqualTo("HTTP 409");

		makeDue(userId);
		WalletLinkedRelayTestAccess.deliverPending(context);
		assertThat(RECEIVED).as("FAILED 는 다시 보내지 않는다").hasSize(1);
	}

	/**
	 * 수신 경로가 없거나 배포 중이라 404 가 나면 그만두지 않고 다시 보낸다. 상태 코드만 같은 다른 409(프록시·다른 오류 코드)도
	 * 영구 거절이 아니다. 경로가 돌아오면 전달된다.
	 */
	@Test
	void retriesMissingRouteAndUnknownConflictUntilTheReceiverIsBack() {
		long userId = linkNewUser("경로없음", "0x0000000000000000000000000000000000000004");

		RESPONSE_STATUS.set(404);
		RESPONSE_BODY.set("{\"code\":\"RESOURCE_NOT_FOUND\",\"message\":\"x\",\"traceId\":\"t\",\"fields\":[],\"details\":null}");
		WalletLinkedRelayTestAccess.deliverPending(context);
		assertThat(row(userId).get("status")).isEqualTo("PENDING");

		RESPONSE_STATUS.set(409);
		RESPONSE_BODY.set("{\"code\":\"CONFLICT\",\"message\":\"x\",\"traceId\":\"t\",\"fields\":[],\"details\":null}");
		makeDue(userId);
		WalletLinkedRelayTestAccess.deliverPending(context);
		assertThat(row(userId).get("status")).isEqualTo("PENDING");

		RESPONSE_STATUS.set(202);
		RESPONSE_BODY.set("{\"data\":{}}");
		makeDue(userId);
		WalletLinkedRelayTestAccess.deliverPending(context);
		assertThat(row(userId).get("status")).isEqualTo("DELIVERED");
		assertThat(row(userId).get("delivery_attempts")).isEqualTo(3);
	}

	@Test
	void backoffDoublesAndStopsAtMax() {
		assertThat(WalletLinkedRelayTestAccess.backoff(context, 1)).isEqualTo(Duration.ofSeconds(1));
		assertThat(WalletLinkedRelayTestAccess.backoff(context, 2)).isEqualTo(Duration.ofSeconds(2));
		assertThat(WalletLinkedRelayTestAccess.backoff(context, 3)).isEqualTo(Duration.ofSeconds(4));
		assertThat(WalletLinkedRelayTestAccess.backoff(context, 10)).isEqualTo(Duration.ofSeconds(4));
	}
}
