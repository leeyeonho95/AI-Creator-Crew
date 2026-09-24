package com.ssafy.aicc.identity.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("aicc.security.local-auth")
public record LocalAuthProperties(
		String key,
		String providerUserId,
		String email,
		String nickname
) {
}
