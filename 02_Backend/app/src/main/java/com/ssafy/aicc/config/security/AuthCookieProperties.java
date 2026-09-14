package com.ssafy.aicc.config.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("aicc.security.cookie")
public record AuthCookieProperties(
		String accessName,
		String refreshName,
		String accessPath,
		String refreshPath,
		boolean secure,
		String sameSite
) {
}
