package com.ssafy.aicc.identity.application;

import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;

public record CurrentUserResult(
		Long userId,
		String nickname,
		String handle,
		UserRole role,
		UserStatus status,
		String walletAddress
) {
}
