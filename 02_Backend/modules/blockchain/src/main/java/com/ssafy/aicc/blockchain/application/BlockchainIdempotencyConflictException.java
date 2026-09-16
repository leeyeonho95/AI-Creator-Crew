package com.ssafy.aicc.blockchain.application;

public class BlockchainIdempotencyConflictException extends RuntimeException {

	public BlockchainIdempotencyConflictException() {
		super("The blockchain request key is already associated with a different payload");
	}
}
