package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.identity.application.NicknameService;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.identity.repository.UserRepository;
import com.ssafy.aicc.identity.token.IssuedTokenPair;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.token.TokenSubject;

import jakarta.servlet.http.Cookie;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class NicknameIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JwtAuthTokenService tokenService;

	@Autowired
	private NicknameService nicknameService;

	@AfterEach
	void cleanDatabase() {
		userRepository.deleteAllInBatch();
	}

	@Test
	void checksNicknameAvailabilityCaseInsensitively() throws Exception {
		userRepository.saveAndFlush(User.create("Artist", Instant.now()));

		mockMvc.perform(get("/api/auth/check-nickname").param("value", "artist"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.available").value(false))
				.andExpect(jsonPath("$.data.reason").value("이미 사용 중인 닉네임입니다."));

		mockMvc.perform(get("/api/auth/check-nickname").param("value", "새작가"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.available").value(true))
				.andExpect(jsonPath("$.data.reason").doesNotExist());
	}

	@Test
	void updatesOwnNicknameAndRejectsDuplicate() throws Exception {
		User user = userRepository.saveAndFlush(User.create("기존이름", Instant.now()));
		userRepository.saveAndFlush(User.create("TakenName", Instant.now()));
		IssuedTokenPair tokens = tokenService.issue(
				new TokenSubject(user.getId(), user.getRole(), user.getStatus()), false);
		Cookie accessCookie = new Cookie("AICC_ACCESS_TOKEN", tokens.accessToken());

		mockMvc.perform(patch("/api/users/me")
					.with(csrf())
					.cookie(accessCookie)
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"nickname\":\" 새이름 \"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.nickname").value("새이름"));

		mockMvc.perform(patch("/api/users/me")
					.with(csrf())
					.cookie(accessCookie)
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"nickname\":\"takenname\"}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NICKNAME_ALREADY_EXISTS"));

		assertThat(userRepository.findById(user.getId()).orElseThrow().getNickname()).isEqualTo("새이름");
	}

	@Test
	void requiresCsrfForNicknameUpdate() throws Exception {
		User user = userRepository.saveAndFlush(User.create("기존이름", Instant.now()));
		IssuedTokenPair tokens = tokenService.issue(
				new TokenSubject(user.getId(), user.getRole(), user.getStatus()), false);

		mockMvc.perform(patch("/api/users/me")
					.cookie(new Cookie("AICC_ACCESS_TOKEN", tokens.accessToken()))
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"nickname\":\"새이름\"}"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	@Test
	void allowsOnlyOneOfConcurrentCaseInsensitiveNicknameUpdates() throws Exception {
		User first = userRepository.saveAndFlush(User.create("첫사용자", Instant.now()));
		User second = userRepository.saveAndFlush(User.create("둘사용자", Instant.now()));
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			List<CompletableFuture<Boolean>> updates = List.of(
					updateNicknameAsync(first.getId(), "SameName", start, executor),
					updateNicknameAsync(second.getId(), "samename", start, executor)
			);
			start.countDown();

			assertThat(updates).extracting(CompletableFuture::join).containsExactlyInAnyOrder(true, false);
			assertThat(userRepository.findAll())
					.filteredOn(user -> user.getNickname().equalsIgnoreCase("samename"))
					.hasSize(1);
		} finally {
			executor.shutdown();
			assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
		}
	}

	private CompletableFuture<Boolean> updateNicknameAsync(
			Long userId,
			String nickname,
			CountDownLatch start,
			ExecutorService executor
	) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				start.await();
				nicknameService.update(userId, nickname);
				return true;
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(exception);
			} catch (BusinessException duplicateNickname) {
				assertThat(duplicateNickname.errorCode()).isEqualTo(IdentityErrorCode.NICKNAME_ALREADY_EXISTS);
				return false;
			}
		}, executor);
	}
}
