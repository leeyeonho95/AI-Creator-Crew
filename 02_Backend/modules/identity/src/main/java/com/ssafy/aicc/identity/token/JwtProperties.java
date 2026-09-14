package com.ssafy.aicc.identity.token;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("aicc.security.jwt")
public record JwtProperties(
		String issuer,
		String audience,
		Duration accessTokenTtl,
		Duration refreshTokenTtl,
		Duration rememberMeRefreshTokenTtl,
		String secretBase64
) {
}
