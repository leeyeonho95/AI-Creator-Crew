package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.ssafy.aicc.identity.repository.AuthIdentityRepository;
import com.ssafy.aicc.identity.repository.UserRepository;

import jakarta.servlet.http.Cookie;

@Import(TestcontainersConfiguration.class)
// 닉네임을 명시해 로컬 .env(LOCAL_AUTH_NICKNAME)가 테스트 결과에 섞이지 않게 한다.
@SpringBootTest(properties = {
		"aicc.security.local-auth.key=integration-test-key",
		"aicc.security.local-auth.nickname=로컬 개발자"
})
@AutoConfigureMockMvc
class LocalAuthenticationIntegrationTests {

	private static final String LOGIN_BODY = """
			{"key":"integration-test-key","rememberMe":true}
			""";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private AuthIdentityRepository authIdentityRepository;

	@AfterEach
	void cleanDatabase() {
		authIdentityRepository.deleteAllInBatch();
		userRepository.deleteAllInBatch();
	}

	@Test
	void logsInAndUsesIssuedAccessCookieForCurrentUser() throws Exception {
		MvcResult login = mockMvc.perform(post("/api/auth/local/login")
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content(LOGIN_BODY))
				.andExpect(status().isOk())
				.andExpect(cookie().httpOnly("AICC_ACCESS_TOKEN", true))
				.andExpect(cookie().httpOnly("AICC_REFRESH_TOKEN", true))
				.andExpect(jsonPath("$.data.userId").isString())
				.andExpect(jsonPath("$.data.role").value("USER"))
				.andExpect(jsonPath("$.data.status").value("ACTIVE"))
				.andExpect(jsonPath("$.data.newlyCreated").value(true))
				.andReturn();

		Cookie accessCookie = login.getResponse().getCookie("AICC_ACCESS_TOKEN");
		assertThat(accessCookie).isNotNull();
		mockMvc.perform(get("/api/users/me").cookie(accessCookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.nickname").value("로컬 개발자"));
	}

	@Test
	void rejectsWrongLocalAuthenticationKeyWithoutLeakingIt() throws Exception {
		mockMvc.perform(post("/api/auth/local/login")
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"key\":\"wrong-key\",\"rememberMe\":false}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
				.andExpect(jsonPath("$.message").value("로그인이 필요합니다."))
				.andExpect(cookie().doesNotExist("AICC_ACCESS_TOKEN"));
	}
}
