package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.ssafy.aicc.identity.application.UserStatusService;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.repository.UserRepository;
import com.ssafy.aicc.identity.token.IssuedTokenPair;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.token.TokenSubject;

import jakarta.servlet.http.Cookie;

/**
 * 토큰 갱신이 DB 의 계정 상태를 다시 보는지 확인한다(features/identity/msa-identity-service.md §5.5).
 *
 * <p>이 회귀가 깨지면 정지된 사용자가 갱신만 계속해 기한 없이 로그인을 유지한다 — 조용한 보안 구멍이다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class RefreshStatusIntegrationTests {

	private static final String ACCESS_COOKIE = "AICC_ACCESS_TOKEN";
	private static final String REFRESH_COOKIE = "AICC_REFRESH_TOKEN";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtAuthTokenService tokens;

	@Autowired
	private UserRepository users;

	@Autowired
	private UserStatusService userStatus;

	@Autowired
	private JdbcTemplate jdbc;

	@AfterEach
	void clean() {
		users.deleteAll();
	}

	private IssuedTokenPair loginAs(User user) {
		return tokens.issue(new TokenSubject(user.getId(), user.getRole(), user.getStatus()), false);
	}

	private MvcResult refresh(String refreshToken) throws Exception {
		return mockMvc.perform(post("/api/auth/refresh").with(csrf())
				.cookie(new Cookie(REFRESH_COOKIE, refreshToken))).andReturn();
	}

	private String cookieValue(MvcResult result, String name) {
		Cookie cookie = result.getResponse().getCookie(name);
		return cookie == null ? null : cookie.getValue();
	}

	@Test
	void suspendedUserCannotRefreshAndSessionIsRevoked() throws Exception {
		User user = users.saveAndFlush(User.create("정지대상", Instant.now()));
		IssuedTokenPair pair = loginAs(user);

		userStatus.suspend(user.getId(), Instant.now());
		assertThat(refresh(pair.refreshToken()).getResponse().getStatus()).isEqualTo(401);

		// 정지를 풀어도 같은 Refresh Token 은 다시 쓸 수 없다 — 세션이 폐기됐다는 뜻이다
		userStatus.restoreActive(user.getId(), Instant.now());
		assertThat(refresh(pair.refreshToken()).getResponse().getStatus()).isEqualTo(401);

		// 새로 로그인하면 된다
		assertThat(refresh(loginAs(users.findById(user.getId()).orElseThrow()).refreshToken())
				.getResponse().getStatus()).isEqualTo(200);
	}

	@Test
	void refreshUsesCurrentRoleFromDatabase() throws Exception {
		User user = users.saveAndFlush(User.create("역할변경", Instant.now()));
		IssuedTokenPair pair = loginAs(user);

		jdbc.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", user.getId());
		MvcResult result = refresh(pair.refreshToken());
		assertThat(result.getResponse().getStatus()).isEqualTo(200);
		assertThat(tokens.parseAccessToken(cookieValue(result, ACCESS_COOKIE)).role()).isEqualTo(UserRole.ADMIN);
	}

	@Test
	void deletedUserCannotRefresh() throws Exception {
		User user = users.saveAndFlush(User.create("삭제대상", Instant.now()));
		IssuedTokenPair pair = loginAs(user);

		users.deleteAll();
		assertThat(refresh(pair.refreshToken()).getResponse().getStatus()).isEqualTo(401);
	}

	@Test
	void activeUserStillRefreshes() throws Exception {
		User user = users.saveAndFlush(User.create("정상사용자", Instant.now()));
		MvcResult result = refresh(loginAs(user).refreshToken());
		assertThat(result.getResponse().getStatus()).isEqualTo(200);
		assertThat(cookieValue(result, ACCESS_COOKIE)).isNotBlank();
		assertThat(cookieValue(result, REFRESH_COOKIE)).isNotBlank();
	}
}
