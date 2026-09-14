package com.ssafy.aicc.identity.application;

import com.ssafy.aicc.identity.domain.AuthProvider;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;

public record IdentityProvisioningResult(
		Long userId,
		AuthProvider provider,
		String providerUserId,
		UserRole role,
		UserStatus status,
		boolean newlyCreated
) {
}
