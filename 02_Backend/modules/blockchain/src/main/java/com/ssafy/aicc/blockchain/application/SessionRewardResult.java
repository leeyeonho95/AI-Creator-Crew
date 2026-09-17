package com.ssafy.aicc.blockchain.application;

import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;

public record SessionRewardResult(
		Long blockchainRequestId,
		String requestId,
		BlockchainRequestStatus status,
		boolean created,
		String errorCode
) {
}
