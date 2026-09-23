package com.ssafy.aicc.blockchain.client;

import java.util.List;

public record RpcTransactionReceipt(
		String transactionHash,
		long blockNumber,
		String blockHash,
		String contractAddress,
		boolean successful,
		List<RpcLog> logs
) {
}
