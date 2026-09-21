package com.ssafy.aicc.blockchain.application;

import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;

public record WorkRegistrationStatus(
		String requestId,
		BlockchainRequestStatus status,
		String contentHash,
		String metadataHash,
		String metadataUri,
		String txHash,
		String contractAddress,
		Long blockNumber,
		int confirmationCount
) {
}
