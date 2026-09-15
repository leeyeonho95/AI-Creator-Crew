package com.ssafy.aicc.blockchain.config;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("aicc.blockchain")
public record BlockchainProperties(
		boolean enabled,
		long chainId,
		int confirmations,
		Listener listener,
		Rpc rpc
) {
	public record Listener(
			URI baseUrl,
			String internalApiKey,
			Duration connectTimeout,
			Duration readTimeout
	) {
	}

	public record Rpc(
			URI url,
			Duration connectTimeout,
			Duration readTimeout
	) {
	}
}
