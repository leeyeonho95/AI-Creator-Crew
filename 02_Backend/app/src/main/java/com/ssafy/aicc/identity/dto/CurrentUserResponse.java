package com.ssafy.aicc.identity.dto;

import com.ssafy.aicc.identity.application.CurrentUserResult;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;

public record CurrentUserResponse(
		String id,
		String nickname,
		String handle,
		UserRole role,
		UserStatus status,
		String walletAddress
) {

	public static CurrentUserResponse from(CurrentUserResult result) {
		return new CurrentUserResponse(
				result.userId().toString(),
				result.nickname(),
				result.handle(),
				result.role(),
				result.status(),
				result.walletAddress()
		);
	}
}
