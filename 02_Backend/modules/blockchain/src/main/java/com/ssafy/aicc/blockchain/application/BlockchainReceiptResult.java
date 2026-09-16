package com.ssafy.aicc.blockchain.application;

import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;

public record BlockchainReceiptResult(
		String requestId,
		BlockchainRequestStatus status,
		String txHash,
		Long blockNumber,
		int confirmationCount
) {
}
