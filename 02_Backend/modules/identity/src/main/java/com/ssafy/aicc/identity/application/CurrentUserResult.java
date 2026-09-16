package com.ssafy.aicc.identity.application;

import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;

public record CurrentUserResult(
		Long userId,
		String nickname,
		UserRole role,
		UserStatus status,
		String walletAddress
) {
}
