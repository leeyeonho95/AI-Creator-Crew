package com.ssafy.aicc.artwork.config;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("aicc.ai")
public record AiAnalysisProperties(
		boolean enabled,
		URI baseUrl,
		String internalKey,
		Duration connectTimeout,
		Duration readTimeout,
		boolean allowMockResults,
		Vocabulary vocabulary
) {
	public record Vocabulary(
			boolean syncEnabled,
			Duration syncDelay,
			Duration initialDelay
	) {
	}
}
