package com.ssafy.aicc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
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
 * 프로필 조각이 응답하지 않을 때(결정 #37 §5). Evaluation 주소를 닫힌 포트로 둔다 — 프로필은 숫자가 서로 얽혀 있어 일부만
 * 보여 주지 않고 503 이다. 없는 사람은 Identity 가 {@code USER_NOT_FOUND} 로 답해 404 다(503 이 아니다).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
		"AICC_SERVICE_INTERNAL_KEY=profile-key",
		"aicc.identity.internal-api.enabled=true",
		"aicc.identity.internal-api.key=profile-key",
		"aicc.composition.internal.enabled=true",
		"aicc.composition.remote.enabled=true",
		"aicc.composition.remote.internal-key=profile-key",
		"aicc.composition.remote.evaluation-base-url=http://127.0.0.1:1"
})
@AutoConfigureMockMvc
class ProfileCompositionDegradedTests {

	private static final int PORT = AdminCompositionTestSupport.freePort();

	@DynamicPropertySource
	static void port(DynamicPropertyRegistry registry) {
		String self = "http://127.0.0.1:" + PORT;
		registry.add("server.port", () -> PORT);
		registry.add("aicc.composition.remote.identity-base-url", () -> self);
		registry.add("aicc.composition.remote.artwork-base-url", () -> self);
		registry.add("aicc.composition.remote.studio-base-url", () -> self);
		registry.add("aicc.composition.remote.mentoring-base-url", () -> self);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long userId;

	@BeforeEach
	void seed() {
		userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "pd-" + UUID.randomUUID().toString().substring(0, 8)).query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	@Test
	void answersUnavailableWhenAFragmentIsDown() throws Exception {
		mockMvc.perform(get("/api/users/" + userId)).andExpect(status().isServiceUnavailable());
		TokenSubject subject = new TokenSubject(userId, UserRole.USER, UserStatus.ACTIVE);
		mockMvc.perform(get("/api/users/me/profile").with(authentication(new UsernamePasswordAuthenticationToken(
						subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))))))
				.andExpect(status().isServiceUnavailable());
	}

	/** 비공개 프로필은 카드만 보고 끊는다 — 다른 조각이 죽어 있어도 503 이 아니라 404 다 */
	@Test
	void answersNotFoundForAPrivateProfileEvenWhenAFragmentIsDown() throws Exception {
		jdbc.sql("UPDATE users SET public_profile = false WHERE id = :id").param("id", userId).update();
		mockMvc.perform(get("/api/users/" + userId)).andExpect(status().isNotFound());
	}

	/** 내 설정은 Evaluation 장애에 막히지 않는다 — 멘토 자격만 없음으로 보고 계정 칸을 그대로 준다 */
	@Test
	void keepsMySettingsWhenEvaluationIsDown() throws Exception {
		TokenSubject subject = new TokenSubject(userId, UserRole.USER, UserStatus.ACTIVE);
		mockMvc.perform(get("/api/users/me/settings").with(authentication(new UsernamePasswordAuthenticationToken(
						subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))))))
				.andExpect(status().isOk());
	}

	@Test
	void answersNotFoundForSomeoneWhoIsNotThere() throws Exception {
		mockMvc.perform(get("/api/users/" + Long.MAX_VALUE)).andExpect(status().isNotFound());
	}
}
