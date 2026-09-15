package com.ssafy.aicc.identity.ssafy;

import com.fasterxml.jackson.annotation.JsonProperty;

record SsafyTokenResponse(
		@JsonProperty("token_type") String tokenType,
		@JsonProperty("access_token") String accessToken,
		@JsonProperty("expires_in") String expiresIn,
		@JsonProperty("refresh_token") String refreshToken,
		@JsonProperty("refresh_token_expires_in") Long refreshTokenExpiresIn,
		String scope
) {
}
