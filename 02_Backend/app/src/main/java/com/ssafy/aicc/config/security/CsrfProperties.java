package com.ssafy.aicc.config.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "aicc.security.csrf")
public record CsrfProperties(String cookieName, String cookiePath, boolean secure) {

	public CsrfProperties {
		if (cookieName == null || cookieName.isBlank()) {
			throw new IllegalArgumentException("CSRF cookie name is required");
		}
		if (cookiePath == null || !cookiePath.startsWith("/")) {
			throw new IllegalArgumentException("CSRF cookie path must start with '/'");
		}
	}
}
