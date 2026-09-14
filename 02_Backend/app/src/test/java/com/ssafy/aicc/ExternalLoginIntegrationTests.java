package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import com.ssafy.aicc.identity.application.AuthenticatedExternalIdentity;
import com.ssafy.aicc.identity.application.ExternalLoginResult;
import com.ssafy.aicc.identity.application.ExternalLoginService;
import com.ssafy.aicc.identity.domain.AuthProvider;
import com.ssafy.aicc.identity.repository.AuthIdentityRepository;
import com.ssafy.aicc.identity.repository.UserRepository;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.token.RefreshSessionStore;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ExternalLoginIntegrationTests {

	@Autowired
	private ExternalLoginService loginService;

	@Autowired
	private JwtAuthTokenService tokenService;

	@Autowired
	private RefreshSessionStore refreshSessionStore;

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
	void completesFirstAndReturningLoginAcrossDatabaseJwtAndRedis() {
		AuthenticatedExternalIdentity externalIdentity = new AuthenticatedExternalIdentity(
				AuthProvider.SSAFY, "ssafy-login-user", "login-user@ssafy.com");

		ExternalLoginResult first = loginService.login(externalIdentity, "첫 사용자", true);
		ExternalLoginResult returning = loginService.login(externalIdentity, null, false);

		assertThat(first.identity().newlyCreated()).isTrue();
		assertThat(returning.identity().newlyCreated()).isFalse();
		assertThat(returning.identity().userId()).isEqualTo(first.identity().userId());
		assertThat(userRepository.count()).isOne();
		assertThat(authIdentityRepository.count()).isOne();
		assertThat(tokenService.parseAccessToken(first.tokens().accessToken()).userId())
				.isEqualTo(first.identity().userId());
		assertThat(refreshSessionStore.find(first.tokens().refreshSessionId())).isPresent();
		assertThat(refreshSessionStore.find(returning.tokens().refreshSessionId())).isPresent();
		assertThat(first.tokens().refreshExpiresAt())
				.isAfter(returning.tokens().refreshExpiresAt());
	}
}
