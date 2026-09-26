package com.ssafy.aicc.blockchain.outbox;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("aicc.blockchain.work-confirmation")
record WorkConfirmationRelayProperties(
		boolean relayEnabled,
		URI artworkBaseUrl,
		String internalApiKey,
		Duration connectTimeout,
		Duration readTimeout,
		Duration fixedDelay,
		Duration leaseDuration,
		Duration retryDelay,
		int batchSize
) {
}
