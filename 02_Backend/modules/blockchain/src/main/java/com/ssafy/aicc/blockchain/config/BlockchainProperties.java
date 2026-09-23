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
	/**
	 * @param mentoringEscrowAddress 멘토링 예치. 비어 있으면 멘토링 요청이 막힌다 -
	 *                               주소를 모르면 예치 영수증을 확인할 수 없고, 확인 없이
	 *                               요청을 세우면 멘토가 공짜로 일하게 된다
	 */
	public record Contracts(
			String crewTokenAddress,
			String workRegistryAddress,
			String mentoringEscrowAddress
	) {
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
