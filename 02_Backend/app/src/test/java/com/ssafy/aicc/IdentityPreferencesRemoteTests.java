package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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

import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * MSA 스택 모드의 내 정보 화면이 계정 칸을 Identity 내부 API 로 읽고 쓴다(결정 #32). 이 테스트는 app 이 Identity 내부 API
 * 도 함께 열고 자기 자신을 실제 HTTP 로 부르게 해 계약(경로·본문·오류 전달)을 왕복으로 확인한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
		"aicc.identity.internal-api.enabled=true",
		"aicc.identity.internal-api.key=pref-key",
		"aicc.identity.preferences.remote.enabled=true",
		"aicc.identity.preferences.remote.internal-key=pref-key"
})
@AutoConfigureMockMvc
class IdentityPreferencesRemoteTests {

	private static final int PORT = freePort();

	@DynamicPropertySource
	static void port(DynamicPropertyRegistry registry) {
		registry.add("server.port", () -> PORT);
		registry.add("aicc.identity.preferences.remote.base-url", () -> "http://127.0.0.1:" + PORT);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long userId;
	private long otherId;
	private String otherNickname;

	@BeforeEach
	void seed() {
		String suffix = UUID.randomUUID().toString().substring(0, 5);
		userId = jdbc.sql("INSERT INTO users (nickname, profile_image) VALUES (:n, 'avatars/x/a.png') RETURNING id")
				.param("n", "원" + suffix).query(Long.class).single();
		otherNickname = "남" + suffix;
		otherId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", otherNickname).query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM identity_outbox WHERE aggregate_id IN (:ids)")
				.param("ids", List.of(Long.toString(userId), Long.toString(otherId))).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:ids)").param("ids", List.of(userId, otherId)).update();
	}

	@Test
	void readsAndWritesAccountFieldsThroughTheIdentityInternalApi() throws Exception {
		mockMvc.perform(get("/api/users/me/settings").with(authentication(actor())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.publicProfile").value(true));

		String nickname = "새" + UUID.randomUUID().toString().substring(0, 5);
		mockMvc.perform(patch("/api/users/me/settings").with(authentication(actor())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"nickname\":\"" + nickname + "\",\"publicProfile\":false,\"promptDefault\":\"public\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.nickname").value(nickname))
				.andExpect(jsonPath("$.data.publicProfile").value(false));
		assertThat(jdbc.sql("SELECT nickname || ':' || public_profile || ':' || prompt_default FROM users WHERE id = :id")
				.param("id", userId).query(String.class).single()).isEqualTo(nickname + ":false:PUBLIC");

		mockMvc.perform(delete("/api/users/me/profile-image").with(authentication(actor())).with(csrf()))
				.andExpect(status().isOk());
		assertThat(jdbc.sql("SELECT profile_image FROM users WHERE id = :id").param("id", userId)
				.query(String.class).optional()).isEmpty();
	}

	/** Identity 가 거절한 사용자 입력은 그 코드 그대로 화면에 간다 */
	@Test
	void passesNicknameRejectionsThrough() throws Exception {
		mockMvc.perform(patch("/api/users/me/settings").with(authentication(actor())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"nickname\":\"" + otherNickname + "\"}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NICKNAME_ALREADY_EXISTS"));
	}

	/** 내부 API 는 키 없이 부를 수 없다(경로 변형 포함) */
	@Test
	void refusesInternalCallsWithoutTheKey() throws Exception {
		HttpClient http = HttpClient.newHttpClient();
		for (String path : List.of("/internal/v1/users/" + userId + "/preferences",
				"/%69nternal/v1/users/" + userId + "/preferences",
				"/internal;a=b/v1/users/" + userId + "/preferences")) {
			HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + PORT + path))
					.method("PATCH", HttpRequest.BodyPublishers.ofString("{\"publicProfile\":false}"))
					.header("Content-Type", "application/json").build(), HttpResponse.BodyHandlers.ofString());
			assertThat(response.statusCode()).as(path).isIn(400, 401, 403, 404);
		}
		assertThat(jdbc.sql("SELECT public_profile FROM users WHERE id = :id").param("id", userId)
				.query(Boolean.class).single()).isTrue();
	}

	private UsernamePasswordAuthenticationToken actor() {
		return new UsernamePasswordAuthenticationToken(new TokenSubject(userId, UserRole.USER, UserStatus.ACTIVE), null,
				List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}

	private static int freePort() {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		} catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
