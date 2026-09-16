package com.ssafy.aicc.blockchain.client;

public record ListenerSubmissionResponse(
		String txHash,
		String status
) {
}
