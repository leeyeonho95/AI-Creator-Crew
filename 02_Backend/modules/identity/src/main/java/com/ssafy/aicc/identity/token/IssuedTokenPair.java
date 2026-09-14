package com.ssafy.aicc.identity.token;

import java.time.Instant;

public record IssuedTokenPair(
		String accessToken,
		Instant accessExpiresAt,
		String refreshToken,
		Instant refreshExpiresAt,
		String refreshSessionId
) {
}
