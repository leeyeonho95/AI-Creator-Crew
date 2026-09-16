package com.ssafy.aicc.blockchain.client;

public record RpcTransactionReceipt(
		String transactionHash,
		long blockNumber,
		String blockHash,
		String contractAddress,
		boolean successful
) {
}
