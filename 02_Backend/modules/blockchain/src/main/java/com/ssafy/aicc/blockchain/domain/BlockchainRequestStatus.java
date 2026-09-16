package com.ssafy.aicc.blockchain.domain;

public enum BlockchainRequestStatus {
	REQUESTED,
	SUBMITTING,
	SUBMITTED,
	CONFIRMING,
	CONFIRMED,
	VOIDED,
	REJECTED,
	UNKNOWN
}
