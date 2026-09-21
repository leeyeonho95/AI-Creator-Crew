package com.ssafy.aicc.blockchain.client;

public record WorkRegistrationRequest(
		int styleId,
		String contentHash,
		String metadataHash,
		String origin,
		String creatorAddress,
		String metadataURI
) {
}
