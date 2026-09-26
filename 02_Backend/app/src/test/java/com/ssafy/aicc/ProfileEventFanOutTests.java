package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
 * 프로필 이벤트를 수신처 둘(app·artwork)에 따로 보내고 따로 재시도한다(MSA 3b, V39). 한 곳이 장애여도 다른
 * 곳은 받고, 모두 끝나야 outbox 행이 닫힌다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.identity.outbox.profile-relay-enabled=true",
		"aicc.identity.outbox.internal-api-key=fanout-key",
		"aicc.identity.outbox.fixed-delay=1h",
		"aicc.identity.outbox.retry-base-delay=1s",
		"aicc.identity.outbox.retry-max-delay=4s"
})
@AutoConfigureMockMvc
class ProfileEventFanOutTests {

	private static final Map<String, AtomicInteger> STATUS = new ConcurrentHashMap<>();
	private static final Map<String, java.util.concurrent.atomic.AtomicReference<String>> BODY = new ConcurrentHashMap<>();
	private static final Map<String, List<String>> RECEIVED = new ConcurrentHashMap<>();
	private static final HttpServer APP = start("app");
	private static final HttpServer ARTWORK = start("artwork");

	private static HttpServer start(String name) {
		STATUS.put(name, new AtomicInteger(200));
		BODY.put(name, new java.util.concurrent.atomic.AtomicReference<>("{\"data\":{}}"));
		RECEIVED.put(name, new CopyOnWriteArrayList<>());
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/internal/v1/identity-events", exchange -> {
				try (InputStream in = exchange.getRequestBody()) {
					RECEIVED.get(name).add(new String(in.readAllBytes(), StandardCharsets.UTF_8));
				}
				byte[] response = BODY.get(name).get().getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(STATUS.get(name).get(), response.length);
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
	static void consumers(DynamicPropertyRegistry registry) {
		registry.add("aicc.identity.outbox.profile-consumers.app",
				() -> "http://127.0.0.1:" + APP.getAddress().getPort());
		registry.add("aicc.identity.outbox.profile-consumers.artwork",
				() -> "http://127.0.0.1:" + ARTWORK.getAddress().getPort());
	}

	@AfterAll
	static void stop() {
		APP.stop(0);
		ARTWORK.stop(0);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ApplicationContext context;

	private long userId;

	@BeforeEach
	void seed() {
		STATUS.values().forEach(status -> status.set(200));
		BODY.values().forEach(body -> body.set("{\"data\":{}}"));
		RECEIVED.values().forEach(List::clear);
		jdbc.sql("UPDATE identity_outbox SET status = 'DELIVERED', delivered_at = now(), next_attempt_at = NULL"
				+ " WHERE status = 'PENDING'").update();
		userId = jdbc.sql("INSERT INTO users (nickname, handle) VALUES (:n, :h) RETURNING id")
				.param("n", "fo-" + UUID.randomUUID().toString().substring(0, 6))
				.param("h", "fo" + UUID.randomUUID().toString().replace("-", "").substring(0, 10))
				.query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM identity_outbox WHERE aggregate_id = :id").param("id", Long.toString(userId)).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	@Test
	void deliversToEveryConsumerAndThenClosesTheEvent() throws Exception {
		rename();
		ProfileEventRelayTestAccess.deliverPending(context);

		assertThat(RECEIVED.get("app")).hasSize(1);
		assertThat(RECEIVED.get("artwork")).hasSize(1);
		assertThat(RECEIVED.get("artwork").get(0)).isEqualTo(RECEIVED.get("app").get(0));
		assertThat(outbox()).containsEntry("status", "DELIVERED");
	}

	/** artwork 가 멈춰도 app 은 받는다. artwork 가 돌아오면 artwork 에만 다시 보내고 그때 닫는다 */
	@Test
	void retriesOnlyTheConsumerThatWasDown() throws Exception {
		rename();
		STATUS.get("artwork").set(503);
		ProfileEventRelayTestAccess.deliverPending(context);

		assertThat(deliveries()).containsEntry("app", "DELIVERED").containsEntry("artwork", "PENDING");
		assertThat(outbox()).containsEntry("status", "PENDING");

		STATUS.get("artwork").set(200);
		jdbc.sql("UPDATE identity_profile_deliveries SET next_attempt_at = now() - interval '1 second'"
				+ " WHERE consumer = 'artwork' AND status = 'PENDING'").update();
		ProfileEventRelayTestAccess.deliverPending(context);

		assertThat(RECEIVED.get("app")).hasSize(1);
		assertThat(RECEIVED.get("artwork")).hasSize(2);
		assertThat(outbox()).containsEntry("status", "DELIVERED");
	}

	/** 수신 경로가 없어(배포 중) 404 가 나면 그 수신처만 다시 보내고, 경로가 돌아오면 전달된다 */
	@Test
	void retriesAConsumerWhoseRouteIsMissingUntilItIsBack() throws Exception {
		rename();
		STATUS.get("artwork").set(404);
		BODY.get("artwork").set("{\"code\":\"RESOURCE_NOT_FOUND\",\"message\":\"x\",\"traceId\":\"t\",\"fields\":[],\"details\":null}");
		ProfileEventRelayTestAccess.deliverPending(context);
		assertThat(deliveries()).containsEntry("app", "DELIVERED").containsEntry("artwork", "PENDING");

		STATUS.get("artwork").set(200);
		BODY.get("artwork").set("{\"data\":{}}");
		jdbc.sql("UPDATE identity_profile_deliveries SET next_attempt_at = now() - interval '1 second'"
				+ " WHERE consumer = 'artwork' AND status = 'PENDING'").update();
		ProfileEventRelayTestAccess.deliverPending(context);
		assertThat(deliveries()).containsEntry("artwork", "DELIVERED");
		assertThat(outbox()).containsEntry("status", "DELIVERED");
	}

	/** 한 수신처가 영구 거절하면 그 줄은 FAILED, 모두 끝난 outbox 행은 FAILED 로 닫히고 원인을 남긴다 */
	@Test
	void closesAsFailedWhenAConsumerRejectsForGood() throws Exception {
		rename();
		STATUS.get("artwork").set(400);
		BODY.get("artwork").set("{\"code\":\"VALIDATION_FAILED\",\"message\":\"x\",\"traceId\":\"t\",\"fields\":[],\"details\":null}");
		ProfileEventRelayTestAccess.deliverPending(context);

		assertThat(deliveries()).containsEntry("app", "DELIVERED").containsEntry("artwork", "FAILED");
		Map<String, Object> outbox = outbox();
		assertThat(outbox).containsEntry("status", "FAILED");
		assertThat((String) outbox.get("last_error")).contains("artwork").contains("HTTP 400");
	}

	private void rename() throws Exception {
		TokenSubject subject = new TokenSubject(userId, UserRole.USER, UserStatus.ACTIVE);
		mockMvc.perform(patch("/api/users/me").with(csrf()).with(authentication(new UsernamePasswordAuthenticationToken(
								subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")))))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"nickname\":\"새" + UUID.randomUUID().toString().substring(0, 5) + "\"}"))
				.andExpect(status().isOk());
	}

	private Map<String, Object> outbox() {
		return jdbc.sql("SELECT status, last_error FROM identity_outbox WHERE aggregate_id = :id"
						+ " AND event_type = 'identity.profile-changed.v1'")
				.param("id", Long.toString(userId)).query().singleRow();
	}

	private Map<String, String> deliveries() {
		Map<String, String> byConsumer = new java.util.TreeMap<>();
		jdbc.sql("SELECT d.consumer, d.status FROM identity_profile_deliveries d JOIN identity_outbox o"
						+ " ON o.id = d.outbox_id WHERE o.aggregate_id = :id")
				.param("id", Long.toString(userId))
				.query((row, index) -> byConsumer.put(row.getString("consumer"), row.getString("status")))
				.list();
		return byConsumer;
	}
}
