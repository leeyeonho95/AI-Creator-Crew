package com.ssafy.aicc.identity.token;

import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;

public record TokenSubject(Long userId, UserRole role, UserStatus status) implements AuthenticatedPrincipal {

	public TokenSubject {
		if (userId == null || role == null || status == null) {
			throw new IllegalArgumentException("token subject fields must not be null");
		}
	}
}
