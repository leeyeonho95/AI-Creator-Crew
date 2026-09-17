package com.ssafy.aicc.blockchain.client;

import java.util.Optional;

public interface ChainRpcClient {

	Optional<RpcTransactionReceipt> getTransactionReceipt(String txHash);

	long getLatestBlockNumber();
}
