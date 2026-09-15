package com.ssafy.aicc.blockchain.client;

public record RpcTransactionReceipt(
		String transactionHash,
		long blockNumber,
		boolean successful
) {
}
