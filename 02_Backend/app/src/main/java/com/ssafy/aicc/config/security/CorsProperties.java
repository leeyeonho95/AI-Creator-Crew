package com.ssafy.aicc.config.security;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "aicc.security.cors")
public record CorsProperties(List<String> allowedOrigins) {

	public CorsProperties {
		allowedOrigins = List.copyOf(allowedOrigins);
		if (allowedOrigins.isEmpty()) {
			throw new IllegalArgumentException("At least one CORS allowed origin is required");
		}
	}
}
