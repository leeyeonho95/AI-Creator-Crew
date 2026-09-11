package com.ssafy.aicc.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import com.ssafy.aicc.identity.domain.AuthProvider;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;

class IdentityProvisioningServiceTest {

	private final IdentityProvisioningTransaction transaction = mock(IdentityProvisioningTransaction.class);
	private final IdentityProvisioningService service = new IdentityProvisioningService(transaction);

	@Test
	void returnsExistingUserAfterConcurrentCreationConflict() {
		AuthenticatedExternalIdentity externalIdentity = new AuthenticatedExternalIdentity(
				AuthProvider.SSAFY,
				"ssafy-user-1",
				"user@ssafy.com"
		);
		IdentityProvisioningResult existing = new IdentityProvisioningResult(
				1L,
				AuthProvider.SSAFY,
				"ssafy-user-1",
				UserRole.USER,
				UserStatus.ACTIVE,
				false
		);
		when(transaction.provision(eq(externalIdentity), eq("사용자"), any()))
				.thenThrow(new DataIntegrityViolationException("duplicate identity"));
		when(transaction.recordExistingLogin(eq(externalIdentity), any()))
				.thenReturn(Optional.of(existing));

		IdentityProvisioningResult result = service.findOrCreate(externalIdentity, "사용자");

		assertThat(result).isEqualTo(existing);
	}
}
