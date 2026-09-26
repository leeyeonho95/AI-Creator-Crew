package com.ssafy.aicc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.IssuedTokenPair;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.token.TokenSubject;

import jakarta.servlet.http.Cookie;

/**
 * 계정 정지는 이미 발급된 Access Token 에도 즉시 적용된다(6단계 정책 3). 관리자 정지 API 가 성공한 바로 다음 요청부터 같은 토큰이
 * 막히고, 복구하면 다시 통과한다. 이 클래스는 app 단독(같은 DB 의 Identity 정본) 모드다 — 원격 모드는 상속한 테스트가 돈다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AccountSuspensionImmediateTests {

	private static final String ACCESS_COOKIE = "AICC_ACCESS_TOKEN";

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	private JwtAuthTokenService tokenService;

	long userId;
	long adminId;
	String handle;

	@BeforeEach
	void seed() {
		String suffix = UUID.randomUUID().toString().substring(0, 6);
		handle = "as" + suffix;
		userId = jdbc.sql("INSERT INTO users (nickname, handle) VALUES (:n, :h) RETURNING id")
				.param("n", "as" + suffix).param("h", handle).query(Long.class).single();
		adminId = jdbc.sql("INSERT INTO users (nickname, role) VALUES (:n, 'ADMIN') RETURNING id")
				.param("n", "aa" + suffix).query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM identity.user_sanctions WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM identity_outbox WHERE aggregate_id IN (:ids)")
				.param("ids", List.of(Long.toString(userId), Long.toString(adminId))).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:a, :b)").param("a", userId).param("b", adminId).update();
	}

	@Test
	void blocksAnExistingTokenRightAfterSuspension() throws Exception {
		IssuedTokenPair tokens = tokenService.issue(new TokenSubject(userId, UserRole.USER, UserStatus.ACTIVE), false);
		Cookie token = new Cookie(ACCESS_COOKIE, tokens.accessToken());
		mockMvc.perform(get("/api/users/me").cookie(token)).andExpect(status().isOk());

		sanction("SUSPENDED").andExpect(status().isOk());
		// 토큰은 아직 유효하고 클레임도 ACTIVE 지만 정본이 정지다 — 통과하지 못한다
		mockMvc.perform(get("/api/users/me").cookie(token)).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/users/me/wallet").cookie(token)).andExpect(status().isUnauthorized());

		sanction("NORMAL").andExpect(status().isOk());
		mockMvc.perform(get("/api/users/me").cookie(token)).andExpect(status().isOk());
	}

	org.springframework.test.web.servlet.ResultActions sanction(String status) throws Exception {
		return mockMvc.perform(post("/api/admin/users/{handle}/sanction", handle)
				.with(authentication(new UsernamePasswordAuthenticationToken(
						new AdminArtworkReviewApiTests.TestPrincipal(adminId), null,
						List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))))
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"status\":\"" + status + "\",\"note\":\"정지 즉시 적용\"}"));
	}
}
