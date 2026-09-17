package com.ssafy.aicc.blockchain.domain;

public enum BlockchainAttemptStatus {
	CREATED,
	SUBMITTED,
	PENDING,
	CONFIRMED,
	VOIDED,
	REJECTED,
	UNKNOWN,
	REPLACED
}
