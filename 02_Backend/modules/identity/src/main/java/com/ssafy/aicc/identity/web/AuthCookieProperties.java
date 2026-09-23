package com.ssafy.aicc.identity.web;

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
