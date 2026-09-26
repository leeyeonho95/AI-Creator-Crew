package com.ssafy.aicc.blockchain.remote;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("aicc.blockchain.remote")
public record BlockchainRemoteProperties(
		boolean enabled,
		URI baseUrl,
		String internalKey,
		Duration connectTimeout,
		Duration readTimeout
) {
}
