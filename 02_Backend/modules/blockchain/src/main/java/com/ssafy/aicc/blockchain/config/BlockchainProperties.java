package com.ssafy.aicc.blockchain.config;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("aicc.blockchain")
public record BlockchainProperties(
		boolean enabled,
		long chainId,
		int confirmations,
		Contracts contracts,
		WorkRegistration workRegistration,
		Listener listener,
		Rpc rpc,
		Polling polling
) {
	public record Contracts(String crewTokenAddress, String workRegistryAddress) {
	}

	public record WorkRegistration(
			boolean enabled,
			Duration submissionDelay,
			int submissionBatchSize,
			Duration reconciliationDelay,
			int reconciliationBatchSize
	) {
	}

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

	public record Polling(
			boolean enabled,
			Duration fixedDelay,
			int batchSize
	) {
	}
}
