package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;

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

/**
 * 제재 정책은 Identity 소유다(결정 #35). MSA 스택 모드의 관리자 화면은 판정을 Identity 내부 API 로 맡기고 목록의 한 줄만
 * 조립한다. 이 테스트는 app 이 Identity 내부 API 도 함께 열고 자기 자신을 실제 HTTP 로 부르게 해 계약을 왕복으로 확인한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
		"aicc.identity.internal-api.enabled=true",
		"aicc.identity.internal-api.key=sanction-key",
		"aicc.identity.sanctions.remote.enabled=true",
		"aicc.identity.sanctions.remote.internal-key=sanction-key"
})
@AutoConfigureMockMvc
class IdentitySanctionRemoteTests {

	private static final int PORT = freePort();

	@DynamicPropertySource
	static void port(DynamicPropertyRegistry registry) {
		registry.add("server.port", () -> PORT);
		registry.add("aicc.identity.sanctions.remote.base-url", () -> "http://127.0.0.1:" + PORT);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long userId;
	private long adminId;
	private String handle;

	@BeforeEach
	void seed() {
		String suffix = UUID.randomUUID().toString().substring(0, 6);
		handle = "sr" + suffix;
		userId = jdbc.sql("INSERT INTO users (nickname, handle) VALUES (:n, :h) RETURNING id")
				.param("n", "sr" + suffix).param("h", handle).query(Long.class).single();
		adminId = jdbc.sql("INSERT INTO users (nickname, role) VALUES (:n, 'ADMIN') RETURNING id")
				.param("n", "sa" + suffix).query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM identity.user_sanctions WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM identity_outbox WHERE aggregate_id IN (:ids)")
				.param("ids", List.of(Long.toString(userId), Long.toString(adminId))).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:ids)").param("ids", List.of(userId, adminId)).update();
	}

	/** 판정 기록과 계정 상태가 Identity 한 곳에서 바뀐다. 보상 차단은 계정을 건드리지 않는다 */
	@Test
	void appliesSanctionsThroughIdentity() throws Exception {
		sanction("REWARD_BLOCKED").andExpect(status().isOk());
		assertThat(row()).isEqualTo("REWARD_BLOCKED:ACTIVE:" + adminId);
		assertThat(eligibility("sanction-key")).contains("\"rewardBlocked\":true");

		sanction("SUSPENDED").andExpect(status().isOk());
		assertThat(row()).isEqualTo("SUSPENDED:SUSPENDED:" + adminId);

		sanction("NORMAL").andExpect(status().isOk());
		assertThat(row()).isEqualTo("NORMAL:ACTIVE:" + adminId);
		assertThat(eligibility("sanction-key")).contains("\"rewardBlocked\":false");
	}

	/** 관리자는 자기 자신에게 어떤 단계도(NORMAL 포함) 정할 수 없다 — 명확한 오류 코드로 거절하고 기록은 남지 않는다 */
	@Test
	void refusesSelfSanction() throws Exception {
		for (String status : List.of("NORMAL", "REWARD_BLOCKED", "SUSPENDED")) {
			mockMvc.perform(post("/api/admin/users/{handle}/sanction", "u" + adminId)
							.with(authentication(new UsernamePasswordAuthenticationToken(
									new AdminArtworkReviewApiTests.TestPrincipal(adminId), null,
									List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))))
							.with(csrf())
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"status\":\"" + status + "\",\"note\":\"자기\"}"))
					.andExpect(status().isForbidden())
					.andExpect(jsonPath("$.code").value("SELF_SANCTION_FORBIDDEN"));
		}
		assertThat(jdbc.sql("SELECT count(*) FROM identity.user_sanctions WHERE user_id = :id")
				.param("id", adminId).query(Long.class).single()).isZero();
	}

	/** 내부 API 는 키 없이 부를 수 없다(경로 변형 포함) */
	@Test
	void refusesInternalCallsWithoutTheKey() throws Exception {
		assertThat(eligibility(null)).contains("UNAUTHENTICATED");
		HttpClient http = HttpClient.newHttpClient();
		for (String path : List.of("/internal/v1/users/" + userId + "/sanctions",
				"/%69nternal/v1/users/" + userId + "/sanctions",
				"/internal;a=b/v1/users/" + userId + "/sanctions")) {
			HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + PORT + path))
					.POST(HttpRequest.BodyPublishers.ofString("{\"status\":\"SUSPENDED\",\"decidedBy\":1}"))
					.header("Content-Type", "application/json").build(), HttpResponse.BodyHandlers.ofString());
			assertThat(response.statusCode()).as(path).isIn(400, 401, 403, 404);
		}
		assertThat(jdbc.sql("SELECT status FROM users WHERE id = :id").param("id", userId)
				.query(String.class).single()).isEqualTo("ACTIVE");
	}

	private org.springframework.test.web.servlet.ResultActions sanction(String status) throws Exception {
		return mockMvc.perform(post("/api/admin/users/{handle}/sanction", handle)
				.with(authentication(new UsernamePasswordAuthenticationToken(
						new AdminArtworkReviewApiTests.TestPrincipal(adminId), null,
						List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))))
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"status\":\"" + status + "\",\"note\":\"테스트\"}"))
				.andExpect(jsonPath("$.data.status").exists());
	}

	private String row() {
		return jdbc.sql("""
				SELECT s.status || ':' || u.status || ':' || s.decided_by
				  FROM identity.user_sanctions s JOIN users u ON u.id = s.user_id WHERE s.user_id = :id
				""").param("id", userId).query(String.class).single();
	}

	private String eligibility(String key) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(
				URI.create("http://127.0.0.1:" + PORT + "/internal/v1/users/" + userId + "/reward-eligibility"));
		if (key != null) {
			request.header("X-Internal-Api-Key", key);
		}
		return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString()).body();
	}

	private static int freePort() {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		} catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
