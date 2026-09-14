package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.InvalidAuthTokenException;
import com.ssafy.aicc.identity.token.IssuedTokenPair;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.token.RefreshSessionStore;
import com.ssafy.aicc.identity.token.TokenSubject;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class JwtAuthTokenIntegrationTests {

	@Autowired
	private JwtAuthTokenService tokenService;

	@Autowired
	private RefreshSessionStore sessionStore;

	@Test
	void persistsRotatesAndRevokesRefreshSessionInRedis() {
		TokenSubject subject = new TokenSubject(42L, UserRole.USER, UserStatus.ACTIVE);
		IssuedTokenPair issued = tokenService.issue(subject, false);

		assertThat(tokenService.parseAccessToken(issued.accessToken())).isEqualTo(subject);
		assertThat(sessionStore.find(issued.refreshSessionId())).isPresent();

		IssuedTokenPair rotated = tokenService.rotate(issued.refreshToken());
		assertThatThrownBy(() -> tokenService.rotate(issued.refreshToken()))
				.isInstanceOf(InvalidAuthTokenException.class);

		tokenService.revoke(rotated.refreshToken());
		assertThat(sessionStore.find(rotated.refreshSessionId())).isEmpty();
		assertThatThrownBy(() -> tokenService.rotate(rotated.refreshToken()))
				.isInstanceOf(InvalidAuthTokenException.class);
	}
}
