package com.ssafy.aicc.blockchain.application;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.application.BlockchainReceiptTransaction.ReceiptPreparation;
import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.client.ChainRpcException;
import com.ssafy.aicc.blockchain.client.ChainRpcFailure;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;

@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class BlockchainReceiptService {

	private final ChainRpcClient chainRpcClient;
	private final BlockchainReceiptTransaction receiptTransaction;
	private final BlockchainProperties properties;

	public BlockchainReceiptService(
			ChainRpcClient chainRpcClient,
			BlockchainReceiptTransaction receiptTransaction,
			BlockchainProperties properties
	) {
		this.chainRpcClient = chainRpcClient;
		this.receiptTransaction = receiptTransaction;
		this.properties = properties;
	}

	public BlockchainReceiptResult refresh(String requestId) {
		ReceiptPreparation preparation = receiptTransaction.prepare(requestId, properties.chainId());
		Optional<RpcTransactionReceipt> receiptOptional =
				chainRpcClient.getTransactionReceipt(preparation.txHash());
		if (receiptOptional.isEmpty()) {
			return new BlockchainReceiptResult(
					preparation.requestId(), preparation.status(), preparation.txHash(),
					preparation.blockNumber(), preparation.confirmationCount());
		}

		RpcTransactionReceipt receipt = receiptOptional.get();
		verifyContract(receipt.contractAddress());
		if (!receipt.successful()) {
			return receiptTransaction.markVoided(preparation, receipt, now());
		}

		long latestBlock = chainRpcClient.getLatestBlockNumber();
		if (latestBlock < receipt.blockNumber()) {
			throw invalidRpcResponse();
		}
		long confirmationCount = latestBlock - receipt.blockNumber() + 1;
		int storedConfirmationCount = confirmationCount > Integer.MAX_VALUE
				? Integer.MAX_VALUE
				: (int) confirmationCount;
		if (confirmationCount < properties.confirmations()) {
			return receiptTransaction.markPending(preparation, receipt, storedConfirmationCount);
		}
		return receiptTransaction.markConfirmed(preparation, receipt, storedConfirmationCount, now());
	}

	private void verifyContract(String actualAddress) {
		if (!properties.contracts().crewTokenAddress().equalsIgnoreCase(actualAddress)) {
			throw invalidRpcResponse();
		}
	}

	private static ChainRpcException invalidRpcResponse() {
		return new ChainRpcException(ChainRpcFailure.INVALID_RESPONSE, null, null);
	}

	private static OffsetDateTime now() {
		return OffsetDateTime.now(ZoneOffset.UTC);
	}
}
