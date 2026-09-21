package com.ssafy.aicc.blockchain.application;

public record WorkRegistrationCommand(
		long artworkId,
		int styleId,
		String contentHash,
		String metadataHash,
		String origin,
		String creatorAddress,
		String metadataUri
) {
}
