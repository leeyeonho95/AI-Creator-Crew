package com.ssafy.aicc.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class AuthIdentityTest {

	@Test
	void recordsSuccessfulLoginAndKeepsLastKnownEmail() {
		Instant createdAt = Instant.parse("2026-09-11T01:00:00Z");
		Instant loggedInAt = Instant.parse("2026-09-11T02:00:00Z");
		User user = User.create("사용자", createdAt);
		AuthIdentity identity = AuthIdentity.create(
				user,
				AuthProvider.SSAFY,
				" ssafy-user ",
				" user@ssafy.com ",
				createdAt
		);

		identity.recordSuccessfulLogin(null, loggedInAt);

		assertThat(identity.getProvider()).isEqualTo(AuthProvider.SSAFY);
		assertThat(identity.getProviderUserId()).isEqualTo("ssafy-user");
		assertThat(identity.getProviderEmail()).isEqualTo("user@ssafy.com");
		assertThat(identity.getLastLoginAt()).isEqualTo(loggedInAt);
		assertThat(identity.getUpdatedAt()).isEqualTo(loggedInAt);
	}
}
