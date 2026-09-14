package com.ssafy.aicc.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ssafy.aicc.identity.domain.AuthProvider;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.IssuedTokenPair;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.token.TokenSubject;

@ExtendWith(MockitoExtension.class)
class ExternalLoginServiceTest {

	@Mock
	private IdentityProvisioningService provisioningService;

	@Mock
	private JwtAuthTokenService tokenService;

	@Test
	void provisionsIdentityAndIssuesTokensWithRememberMePolicy() {
		AuthenticatedExternalIdentity externalIdentity = new AuthenticatedExternalIdentity(
				AuthProvider.SSAFY, "ssafy-user-1", "user@ssafy.com");
		IdentityProvisioningResult identity = new IdentityProvisioningResult(
				1L, AuthProvider.SSAFY, "ssafy-user-1", UserRole.USER, UserStatus.ACTIVE, true);
		IssuedTokenPair tokens = new IssuedTokenPair(
				"access", Instant.parse("2030-01-01T00:15:00Z"),
				"refresh", Instant.parse("2030-01-15T00:00:00Z"), "session-id");
		when(provisioningService.findOrCreate(externalIdentity, "도시산책")).thenReturn(identity);
		when(tokenService.issue(new TokenSubject(1L, UserRole.USER, UserStatus.ACTIVE), true))
				.thenReturn(tokens);
		ExternalLoginService service = new ExternalLoginService(provisioningService, tokenService);

		ExternalLoginResult result = service.login(externalIdentity, "도시산책", true);

		assertThat(result.identity()).isEqualTo(identity);
		assertThat(result.tokens()).isEqualTo(tokens);
		verify(tokenService).issue(new TokenSubject(1L, UserRole.USER, UserStatus.ACTIVE), true);
	}
}
