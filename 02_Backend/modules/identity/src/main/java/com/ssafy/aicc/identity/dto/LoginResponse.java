package com.ssafy.aicc.identity.dto;

import java.time.Instant;

import com.ssafy.aicc.identity.application.ExternalLoginResult;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;

public record LoginResponse(
		String userId,
		UserRole role,
		UserStatus status,
		boolean newlyCreated,
		Instant accessExpiresAt
) {

	public static LoginResponse from(ExternalLoginResult result) {
		return new LoginResponse(
				result.identity().userId().toString(),
				result.identity().role(),
				result.identity().status(),
				result.identity().newlyCreated(),
				result.tokens().accessExpiresAt()
		);
	}
}
