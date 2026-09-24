package com.ssafy.aicc;

import static org.hamcrest.Matchers.containsString;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.InvalidAuthTokenException;
import com.ssafy.aicc.identity.token.IssuedTokenPair;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.repository.UserRepository;
import com.ssafy.aicc.identity.token.TokenSubject;

import jakarta.servlet.http.Cookie;

@Import({TestcontainersConfiguration.class, AuthHttpIntegrationTests.TestConfig.class})
@SpringBootTest
@AutoConfigureMockMvc
class AuthHttpIntegrationTests {

	private static final String ACCESS_COOKIE = "AICC_ACCESS_TOKEN";
	private static final String REFRESH_COOKIE = "AICC_REFRESH_TOKEN";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtAuthTokenService tokenService;

	@Autowired
	private UserRepository userRepository;

	@AfterEach
	void cleanDatabase() {
		userRepository.deleteAll();
	}

	@Test
	void authenticatesProtectedApiFromAccessTokenCookie() throws Exception {
		// 인증은 요청마다 Identity 정본의 계정 상태를 본다(6단계 정책 3) — 토큰의 주인이 실제로 있어야 한다
		User user = userRepository.saveAndFlush(User.create("쿠키인증", Instant.now()));
		IssuedTokenPair tokens = tokenService.issue(
				new TokenSubject(user.getId(), UserRole.USER, UserStatus.ACTIVE), false);

		mockMvc.perform(get("/api/auth-test/subject")
					.cookie(new Cookie(ACCESS_COOKIE, tokens.accessToken())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.userId").value(user.getId()))
				.andExpect(jsonPath("$.data.role").value("USER"));
	}

	@Test
	void rejectsProtectedApiWhenAccessTokenIsInvalid() throws Exception {
		mockMvc.perform(get("/api/auth-test/subject")
					.cookie(new Cookie(ACCESS_COOKIE, "invalid-token")))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void rotatesRefreshTokenAndWritesHttpOnlyCookies() throws Exception {
		// 갱신은 DB 의 계정 상태를 다시 본다. 토큰만 있고 DB 에 없는 사용자는 갱신되지 않는다
		User user = userRepository.saveAndFlush(User.create("회전검증", Instant.now()));
		IssuedTokenPair tokens = tokenService.issue(
				new TokenSubject(user.getId(), user.getRole(), user.getStatus()), true);

		mockMvc.perform(post("/api/auth/refresh")
					.with(csrf())
					.cookie(new Cookie(REFRESH_COOKIE, tokens.refreshToken())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.accessExpiresAt").isNotEmpty())
				.andExpect(result -> assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
						.anySatisfy(value -> assertThat(value).startsWith(ACCESS_COOKIE + "="))
						.anySatisfy(value -> assertThat(value).startsWith(REFRESH_COOKIE + "=")))
				.andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")))
				.andExpect(result -> assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
						.anySatisfy(value -> assertThat(value)
								.contains("Path=/", "HttpOnly", "SameSite=Lax"))
						.anySatisfy(value -> assertThat(value)
								.contains("Path=/api/auth", "HttpOnly", "SameSite=Lax")));

		mockMvc.perform(post("/api/auth/refresh")
					.with(csrf())
					.cookie(new Cookie(REFRESH_COOKIE, tokens.refreshToken())))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void refreshRequiresCookieAndCsrfToken() throws Exception {
		mockMvc.perform(post("/api/auth/refresh").with(csrf()))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
				.andExpect(jsonPath("$.message").value("로그인이 필요합니다."));

		IssuedTokenPair tokens = tokenService.issue(activeUser(), false);
		mockMvc.perform(post("/api/auth/refresh")
					.cookie(new Cookie(REFRESH_COOKIE, tokens.refreshToken())))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	@Test
	void logoutIsIdempotentAndExpiresBothCookies() throws Exception {
		IssuedTokenPair tokens = tokenService.issue(activeUser(), false);

		mockMvc.perform(post("/api/auth/logout")
					.with(csrf())
					.cookie(new Cookie(REFRESH_COOKIE, tokens.refreshToken())))
				.andExpect(status().isNoContent())
				.andExpect(content().string(""))
				.andExpect(result -> assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
						.anySatisfy(value -> assertThat(value).startsWith(ACCESS_COOKIE + "=;"))
						.anySatisfy(value -> assertThat(value).startsWith(REFRESH_COOKIE + "=;")));

		assertThatThrownBy(() -> tokenService.rotate(tokens.refreshToken()))
				.isInstanceOf(InvalidAuthTokenException.class);

		mockMvc.perform(post("/api/auth/logout").with(csrf()))
				.andExpect(status().isNoContent());
	}

	private TokenSubject activeUser() {
		return new TokenSubject(42L, UserRole.USER, UserStatus.ACTIVE);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class TestConfig {

		@Bean
		TestAuthController testAuthController() {
			return new TestAuthController();
		}
	}

	@RestController
	static class TestAuthController {

		@GetMapping("/api/auth-test/subject")
		ApiResponse<TokenSubject> subject(@AuthenticationPrincipal TokenSubject subject) {
			return ApiResponse.of(subject);
		}
	}
}
