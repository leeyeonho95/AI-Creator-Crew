package com.ssafy.aicc.blockchain.application;

import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;

public record GameRewardSubmission(
		String requestId,
		BlockchainRequestStatus status,
		String txHash,
		String errorCode
) {
}
