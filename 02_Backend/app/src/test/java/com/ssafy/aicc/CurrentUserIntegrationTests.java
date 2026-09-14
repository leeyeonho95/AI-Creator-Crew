package com.ssafy.aicc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.repository.UserRepository;
import com.ssafy.aicc.identity.token.IssuedTokenPair;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.token.TokenSubject;

import jakarta.servlet.http.Cookie;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class CurrentUserIntegrationTests {

	private static final String ACCESS_COOKIE = "AICC_ACCESS_TOKEN";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JwtAuthTokenService tokenService;

	@AfterEach
	void cleanDatabase() {
		userRepository.deleteAll();
	}

	@Test
	void returnsCurrentUserFromDatabase() throws Exception {
		User user = userRepository.saveAndFlush(User.create("도시산책", Instant.now()));
		IssuedTokenPair tokens = tokenService.issue(
				new TokenSubject(user.getId(), user.getRole(), user.getStatus()), false);

		mockMvc.perform(get("/api/users/me")
					.cookie(new Cookie(ACCESS_COOKIE, tokens.accessToken())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.id").value(user.getId().toString()))
				.andExpect(jsonPath("$.data.nickname").value("도시산책"))
				.andExpect(jsonPath("$.data.role").value("USER"))
				.andExpect(jsonPath("$.data.status").value("ACTIVE"));
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(get("/api/users/me"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void rejectsTokenWhenItsUserNoLongerExists() throws Exception {
		User user = userRepository.saveAndFlush(User.create("삭제대상", Instant.now()));
		IssuedTokenPair tokens = tokenService.issue(
				new TokenSubject(user.getId(), user.getRole(), user.getStatus()), false);
		userRepository.deleteById(user.getId());
		userRepository.flush();

		mockMvc.perform(get("/api/users/me")
					.cookie(new Cookie(ACCESS_COOKIE, tokens.accessToken())))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void rejectsValidTokenWhenItsDatabaseUserNoLongerExists() throws Exception {
		User user = userRepository.saveAndFlush(User.create("탈퇴사용자", Instant.now()));
		IssuedTokenPair tokens = tokenService.issue(
				new TokenSubject(user.getId(), user.getRole(), user.getStatus()), false);
		userRepository.delete(user);
		userRepository.flush();

		mockMvc.perform(get("/api/users/me")
					.cookie(new Cookie(ACCESS_COOKIE, tokens.accessToken())))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}
}
