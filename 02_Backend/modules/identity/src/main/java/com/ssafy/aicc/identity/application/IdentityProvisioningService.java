package com.ssafy.aicc.identity.application;

import java.time.Instant;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.identity.error.IdentityErrorCode;

@Service
public class IdentityProvisioningService {

	private final IdentityProvisioningTransaction provisioningTransaction;

	public IdentityProvisioningService(IdentityProvisioningTransaction provisioningTransaction) {
		this.provisioningTransaction = provisioningTransaction;
	}

	public IdentityProvisioningResult findOrCreate(
			AuthenticatedExternalIdentity externalIdentity,
			String initialNickname
	) {
		if (externalIdentity == null) {
			throw new IllegalArgumentException("externalIdentity must not be null");
		}

		Instant authenticatedAt = Instant.now();
		try {
			return provisioningTransaction.provision(externalIdentity, initialNickname, authenticatedAt);
		} catch (DataIntegrityViolationException creationConflict) {
			return provisioningTransaction.recordExistingLogin(externalIdentity, authenticatedAt)
					.orElseThrow(() -> new BusinessException(IdentityErrorCode.NICKNAME_ALREADY_EXISTS));
		}
	}
}
