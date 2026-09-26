package com.ssafy.aicc.blockchain.api;

import java.time.OffsetDateTime;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;

public record BlockchainRequestResponse(
		String requestId,
		BlockchainRequestType type,
		BlockchainReferenceType referenceType,
		String referenceId,
		BlockchainRequestStatus status,
		boolean created,
		String txHash,
		String errorCode,
		Long blockNumber,
		int confirmationCount,
		OffsetDateTime completedAt
) {
}
