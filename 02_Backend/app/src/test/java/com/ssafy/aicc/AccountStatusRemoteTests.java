package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.admin.account.AccountStatusRelay;
import com.sun.net.httpserver.HttpServer;

/**
 * 제재가 정한 계정 상태를 Identity 내부 API 로 보낸다(결정 #30). 원격 모드의 app 은 {@code identity.users} 에 쓰지 않고
 * outbox 에 의도를 남기며, relay 가 커밋 뒤에 보낸다. Identity 는 가짜 서버다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.sanction.account-status.remote.enabled=true",
		"aicc.sanction.account-status.remote.internal-key=account-key",
		// 테스트가 직접 부른다
		"aicc.sanction.account-status.remote.initial-delay=1h",
		"aicc.sanction.account-status.remote.fixed-delay=1h"
})
@AutoConfigureMockMvc
class AccountStatusRemoteTests {

	private static final HttpServer IDENTITY;
	private static final AtomicInteger RESPONSE = new AtomicInteger(200);
	/** 오류 응답 본문. Identity 컨트롤러는 공통 오류 형식({@code code}), 경로가 없는 곳은 그 밖의 본문을 준다 */
	private static final java.util.concurrent.atomic.AtomicReference<String> ERROR_BODY =
			new java.util.concurrent.atomic.AtomicReference<>("{}");
	private static final List<String> RECEIVED = new CopyOnWriteArrayList<>();

	static {
		try {
			IDENTITY = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			IDENTITY.createContext("/internal/v1/users/", exchange -> {
				boolean authorized = "account-key".equals(exchange.getRequestHeaders().getFirst("X-Internal-Api-Key"));
				String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				RECEIVED.add(exchange.getRequestURI().getPath() + " " + body);
				int status = authorized ? RESPONSE.get() : 401;
				byte[] response = (status == 200 ? "{}" : ERROR_BODY.get()).getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(status, response.length);
				exchange.getResponseBody().write(response);
				exchange.close();
			});
			IDENTITY.start();
		} catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}

	@DynamicPropertySource
	static void identity(DynamicPropertyRegistry registry) {
		registry.add("aicc.sanction.account-status.remote.identity-base-url",
				() -> "http://127.0.0.1:" + IDENTITY.getAddress().getPort());
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private AccountStatusRelay relay;

	private long userId;
	private long adminId;
	private String handle;

	@BeforeEach
	void seed() {
		RESPONSE.set(200);
		ERROR_BODY.set("{}");
		RECEIVED.clear();
		jdbc.sql("DELETE FROM account_status_outbox").update();
		String suffix = UUID.randomUUID().toString().substring(0, 6);
		handle = "as" + suffix;
		userId = jdbc.sql("INSERT INTO users (nickname, handle) VALUES (:n, :h) RETURNING id")
				.param("n", "as" + suffix).param("h", handle).query(Long.class).single();
		adminId = jdbc.sql("INSERT INTO users (nickname, role) VALUES (:n, 'ADMIN') RETURNING id")
				.param("n", "ad" + suffix).query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM account_status_outbox").update();
		jdbc.sql("DELETE FROM user_sanctions WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:ids)").param("ids", List.of(userId, adminId)).update();
	}

	/** 정지는 outbox 에만 남고 계정은 그대로다. relay 가 보내면 DELIVERED */
	@Test
	void sendsTheSuspensionAfterCommitInsteadOfWritingIdentity() throws Exception {
		sanction("SUSPENDED").andExpect(status().isOk());

		assertThat(accountStatus()).isEqualTo("ACTIVE");
		assertThat(outbox()).containsExactly("SUSPENDED:PENDING");
		assertThat(RECEIVED).isEmpty();

		assertThat(relay.deliverDue()).isEqualTo(1);
		assertThat(RECEIVED).singleElement().asString()
				.startsWith("/internal/v1/users/" + userId + "/status ")
				.contains("\"status\":\"SUSPENDED\"");
		assertThat(outbox()).containsExactly("SUSPENDED:DELIVERED");
	}

	/** 정지 뒤 곧바로 해제하면 마지막 것만 보낸다 */
	@Test
	void sendsOnlyTheLatestIntentPerUser() throws Exception {
		sanction("SUSPENDED").andExpect(status().isOk());
		sanction("NORMAL").andExpect(status().isOk());
		// 계정을 건드리지 않는 단계는 의도를 남기지 않는다
		sanction("REWARD_BLOCKED").andExpect(status().isOk());

		relay.deliverDue();

		assertThat(RECEIVED).singleElement().asString().contains("\"status\":\"ACTIVE\"");
		assertThat(outbox()).containsExactly("SUSPENDED:SUPERSEDED", "ACTIVE:DELIVERED");
	}

	/** Identity 가 멈춰 있으면 다시 보내고, 갈 수 없는 전이(409)는 닫는다 */
	@Test
	void retriesWhileIdentityIsDownAndClosesRejectedTransitions() throws Exception {
		sanction("SUSPENDED").andExpect(status().isOk());
		RESPONSE.set(503);
		relay.deliverDue();
		assertThat(outbox()).containsExactly("SUSPENDED:PENDING");
		assertThat(jdbc.sql("SELECT attempts FROM account_status_outbox").query(Integer.class).single()).isOne();
		// 다음 시도 전에는 다시 보내지 않는다
		relay.deliverDue();
		assertThat(RECEIVED).hasSize(1);

		// 경로가 없어서 난 404 는 "없는 사용자"가 아니다 — 계속 보낸다. Gateway(HTML)든 Spring(RESOURCE_NOT_FOUND)이든
		RESPONSE.set(404);
		for (String notARoute : List.of("<html>404 Not Found</html>", "{\"code\":\"RESOURCE_NOT_FOUND\"}")) {
			ERROR_BODY.set(notARoute);
			makeDue();
			relay.deliverDue();
			assertThat(outbox()).as(notARoute).containsExactly("SUSPENDED:PENDING");
		}

		RESPONSE.set(409);
		ERROR_BODY.set("{\"code\":\"CONFLICT\",\"message\":\"갈 수 없는 전이\"}");
		makeDue();
		relay.deliverDue();
		assertThat(outbox()).containsExactly("SUSPENDED:FAILED");
	}

	private void makeDue() {
		jdbc.sql("UPDATE account_status_outbox SET next_attempt_at = now() - interval '1 second'").update();
	}

	private org.springframework.test.web.servlet.ResultActions sanction(String status) throws Exception {
		return mockMvc.perform(post("/api/admin/users/{handle}/sanction", handle)
				.with(authentication(new UsernamePasswordAuthenticationToken(
						new AdminArtworkReviewApiTests.TestPrincipal(adminId), null,
						List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))))
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"status\":\"" + status + "\",\"note\":\"테스트\"}"));
	}

	private String accountStatus() {
		return jdbc.sql("SELECT status FROM users WHERE id = :id").param("id", userId).query(String.class).single();
	}

	private List<String> outbox() {
		return jdbc.sql("SELECT target_status || ':' || status FROM account_status_outbox ORDER BY id")
				.query(String.class).list();
	}
}
