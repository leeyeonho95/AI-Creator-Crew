package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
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
import com.ssafy.aicc.identity.repository.AuthIdentityRepository;
import com.ssafy.aicc.identity.repository.UserRepository;
import com.ssafy.aicc.identity.ssafy.SsafyAuthenticationProvider;

import jakarta.servlet.http.Cookie;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.auth.ssafy.client-id=test-client",
		"aicc.auth.ssafy.client-secret=test-secret",
		"aicc.auth.ssafy.redirect-uri=http://localhost:8080/api/auth/ssafy/callback"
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

		mockMvc.perform(get("/api/auth/ssafy/callback")
						.queryParam("code", "authorization-code")
						.queryParam("state", state)
						.cookie(stateCookie))
				.andExpect(status().isOk())
				.andExpect(cookie().httpOnly("AICC_ACCESS_TOKEN", true))
				.andExpect(cookie().httpOnly("AICC_REFRESH_TOKEN", true))
				.andExpect(jsonPath("$.data.newlyCreated").value(true));

		mockMvc.perform(get("/api/auth/ssafy/callback")
						.queryParam("code", "authorization-code")
						.queryParam("state", state)
						.cookie(stateCookie))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_OAUTH_STATE"));

		assertThat(userRepository.count()).isOne();
		assertThat(authIdentityRepository.count()).isOne();
	}

	@Test
	void rejectsCallbackWhenBrowserStateCookieDoesNotMatch() throws Exception {
		mockMvc.perform(get("/api/auth/ssafy/callback")
						.queryParam("code", "authorization-code")
						.queryParam("state", "request-state")
						.cookie(new Cookie("AICC_SSAFY_OAUTH_STATE", "different-state")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_OAUTH_STATE"));
	}
}
