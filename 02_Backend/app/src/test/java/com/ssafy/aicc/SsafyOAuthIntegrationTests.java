package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponentsBuilder;

import com.ssafy.aicc.identity.application.AuthenticatedExternalIdentity;
import com.ssafy.aicc.identity.domain.AuthProvider;
import com.ssafy.aicc.identity.google.GoogleAuthenticationProvider;
import com.ssafy.aicc.identity.kakao.KakaoAuthenticationProvider;
import com.ssafy.aicc.identity.repository.AuthIdentityRepository;
import com.ssafy.aicc.identity.repository.UserRepository;
import com.ssafy.aicc.identity.ssafy.SsafyAuthenticationProvider;

import jakarta.servlet.http.Cookie;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.auth.ssafy.client-id=test-client",
		"aicc.auth.ssafy.client-secret=test-secret",
		"aicc.auth.ssafy.redirect-uri=http://localhost:8080/api/auth/ssafy/callback",
		"aicc.auth.ssafy.login-success-uri=http://localhost:8080/dev/auth-test",
		"aicc.auth.ssafy.login-failure-uri=http://localhost:8080/dev/auth-test",
		"aicc.auth.google.client-id=google-client",
		"aicc.auth.google.client-secret=google-secret",
		"aicc.auth.google.redirect-uri=http://localhost:8080/api/auth/google/callback",
		"aicc.auth.google.login-success-uri=http://localhost:8080/dev/auth-test",
		"aicc.auth.google.login-failure-uri=http://localhost:8080/dev/auth-test",
		"aicc.auth.kakao.client-id=kakao-client",
		"aicc.auth.kakao.client-secret=kakao-secret",
		"aicc.auth.kakao.redirect-uri=http://localhost:8080/api/auth/kakao/callback",
		"aicc.auth.kakao.login-success-uri=http://localhost:8080/dev/auth-test",
		"aicc.auth.kakao.login-failure-uri=http://localhost:8080/dev/auth-test"
})
@AutoConfigureMockMvc
class SsafyOAuthIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private AuthIdentityRepository authIdentityRepository;

	@MockitoBean
	private SsafyAuthenticationProvider authenticationProvider;

	@MockitoBean
	private GoogleAuthenticationProvider googleAuthenticationProvider;

	@MockitoBean
	private KakaoAuthenticationProvider kakaoAuthenticationProvider;

	@AfterEach
	void cleanDatabase() {
		authIdentityRepository.deleteAllInBatch();
		userRepository.deleteAllInBatch();
	}

	@Test
	void redirectsWithStateThenCompletesLoginOnlyOnce() throws Exception {
		when(authenticationProvider.authenticate(any())).thenReturn(new AuthenticatedExternalIdentity(
				AuthProvider.SSAFY, "ssafy-user", "user@ssafy.com", "SSAFY 사용자"));

		MvcResult start = mockMvc.perform(get("/api/auth/ssafy/login")
						.queryParam("nickname", "AICC 사용자")
						.queryParam("rememberMe", "true"))
				.andExpect(status().isFound())
				.andExpect(header().string("Location", org.hamcrest.Matchers.startsWith(
						"https://project.ssafy.com/oauth/sso-check?")))
				.andExpect(cookie().httpOnly("AICC_SSAFY_OAUTH_STATE", true))
				.andReturn();

		String location = start.getResponse().getHeader("Location");
		String state = UriComponentsBuilder.fromUriString(location).build().getQueryParams().getFirst("state");
		Cookie stateCookie = start.getResponse().getCookie("AICC_SSAFY_OAUTH_STATE");
		assertThat(state).isNotBlank();
		assertThat(stateCookie).isNotNull();

		MvcResult callback = mockMvc.perform(get("/api/auth/ssafy/callback")
						.queryParam("code", "authorization-code")
						.queryParam("state", state)
						.cookie(stateCookie))
				.andExpect(status().isFound())
				.andExpect(header().string("Location", "http://localhost:8080/dev/auth-test?result=success&provider=ssafy"))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(header().string("Referrer-Policy", "no-referrer"))
				.andExpect(cookie().httpOnly("AICC_ACCESS_TOKEN", true))
				.andExpect(cookie().httpOnly("AICC_REFRESH_TOKEN", true))
				.andExpect(cookie().maxAge("AICC_SSAFY_OAUTH_STATE", 0))
				.andReturn();

		mockMvc.perform(get("/api/users/me")
						.cookie(callback.getResponse().getCookie("AICC_ACCESS_TOKEN")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.nickname").value("AICC 사용자"));

		mockMvc.perform(get("/api/auth/ssafy/callback")
						.queryParam("code", "authorization-code")
						.queryParam("state", state)
						.cookie(stateCookie))
				.andExpect(status().isFound())
				.andExpect(header().string("Location",
						"http://localhost:8080/dev/auth-test?result=failure&reason=INVALID_OAUTH_STATE&provider=ssafy"));

		assertThat(userRepository.count()).isOne();
		assertThat(authIdentityRepository.count()).isOne();
	}

	@Test
	void rejectsCallbackWhenBrowserStateCookieDoesNotMatch() throws Exception {
		mockMvc.perform(get("/api/auth/ssafy/callback")
						.queryParam("code", "authorization-code")
						.queryParam("state", "request-state")
						.cookie(new Cookie("AICC_SSAFY_OAUTH_STATE", "different-state")))
				.andExpect(status().isFound())
				.andExpect(header().string("Location",
						"http://localhost:8080/dev/auth-test?result=failure&reason=INVALID_OAUTH_STATE&provider=ssafy"));
	}

	@Test
	void redirectsProviderDenialToFailurePageAndConsumesState() throws Exception {
		MvcResult start = mockMvc.perform(get("/api/auth/ssafy/login"))
				.andExpect(status().isFound())
				.andReturn();
		String state = UriComponentsBuilder.fromUriString(start.getResponse().getHeader("Location"))
				.build().getQueryParams().getFirst("state");
		Cookie stateCookie = start.getResponse().getCookie("AICC_SSAFY_OAUTH_STATE");

		mockMvc.perform(get("/api/auth/ssafy/callback")
						.queryParam("error", "access_denied")
						.queryParam("error_description", "The user denied access")
						.queryParam("state", state)
						.cookie(stateCookie))
				.andExpect(status().isFound())
				.andExpect(header().string("Location",
						"http://localhost:8080/dev/auth-test?result=failure&reason=SSAFY_AUTHENTICATION_FAILED&provider=ssafy"))
				.andExpect(cookie().maxAge("AICC_SSAFY_OAUTH_STATE", 0));
	}

	@Test
	void servesLocalOAuthTestPage() throws Exception {
		mockMvc.perform(get("/dev/auth-test"))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith("text/html"))
				.andExpect(content().string(org.hamcrest.Matchers.containsString("AICC 로컬 기능 확인")));
	}

	@Test
	void completesGoogleLoginWithSharedStateFlow() throws Exception {
		when(googleAuthenticationProvider.authenticate(any())).thenReturn(new AuthenticatedExternalIdentity(
				AuthProvider.GOOGLE, "google-user", "user@gmail.com", "Google User"));

		MvcResult start = mockMvc.perform(get("/api/auth/google/login"))
				.andExpect(status().isFound())
				.andExpect(header().string("Location", org.hamcrest.Matchers.startsWith(
						"https://accounts.google.com/o/oauth2/v2/auth?")))
				.andExpect(cookie().httpOnly("AICC_GOOGLE_OAUTH_STATE", true))
				.andReturn();
		String state = UriComponentsBuilder.fromUriString(start.getResponse().getHeader("Location"))
				.build().getQueryParams().getFirst("state");

		mockMvc.perform(get("/api/auth/google/callback")
						.queryParam("code", "authorization-code")
						.queryParam("state", state)
						.cookie(start.getResponse().getCookie("AICC_GOOGLE_OAUTH_STATE")))
				.andExpect(status().isFound())
				.andExpect(header().string("Location",
						"http://localhost:8080/dev/auth-test?result=success&provider=google"))
				.andExpect(cookie().httpOnly("AICC_ACCESS_TOKEN", true));
	}

	@Test
	void redirectsKakaoDenialWithReturnedState() throws Exception {
		MvcResult start = mockMvc.perform(get("/api/auth/kakao/login"))
				.andExpect(status().isFound())
				.andExpect(header().string("Location", org.hamcrest.Matchers.startsWith(
						"https://kauth.kakao.com/oauth/authorize?")))
				.andExpect(cookie().httpOnly("AICC_KAKAO_OAUTH_STATE", true))
				.andReturn();
		String state = UriComponentsBuilder.fromUriString(start.getResponse().getHeader("Location"))
				.build().getQueryParams().getFirst("state");

		mockMvc.perform(get("/api/auth/kakao/callback")
						.queryParam("error", "access_denied")
						.queryParam("error_description", "User denied access")
						.queryParam("state", state)
						.cookie(start.getResponse().getCookie("AICC_KAKAO_OAUTH_STATE")))
				.andExpect(status().isFound())
				.andExpect(header().string("Location",
						"http://localhost:8080/dev/auth-test?result=failure&reason=KAKAO_AUTHENTICATION_FAILED&provider=kakao"));
	}
}
