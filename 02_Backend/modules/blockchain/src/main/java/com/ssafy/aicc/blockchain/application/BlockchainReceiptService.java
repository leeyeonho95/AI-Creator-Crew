package com.ssafy.aicc.blockchain.application;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.math.BigInteger;
import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.application.BlockchainReceiptTransaction.ReceiptPreparation;
import com.ssafy.aicc.blockchain.application.BlockchainReceiptTransaction.ConfirmedWorkRegistrationPreparation;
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
	private final WorkRegistrationEventDecoder workRegistrationEventDecoder;
	private final MentoringRequestedEventDecoder mentoringEventDecoder;
	private final BlockchainProperties properties;

	public BlockchainReceiptService(
			ChainRpcClient chainRpcClient,
			BlockchainReceiptTransaction receiptTransaction,
			WorkRegistrationEventDecoder workRegistrationEventDecoder,
			MentoringRequestedEventDecoder mentoringEventDecoder,
			BlockchainProperties properties
	) {
		this.chainRpcClient = chainRpcClient;
		this.receiptTransaction = receiptTransaction;
		this.workRegistrationEventDecoder = workRegistrationEventDecoder;
		this.mentoringEventDecoder = mentoringEventDecoder;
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
		verifyContract(preparation, receipt.contractAddress());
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
		if (preparation.mentoringReleaseId().isPresent()
				&& !mentoringEventDecoder.isReleased(receipt,
						properties.contracts().mentoringEscrowAddress(),
						BigInteger.valueOf(preparation.mentoringReleaseId().orElseThrow()))) {
			throw invalidRpcResponse();
		}
		if (preparation.mentoringRefundId().isPresent()
				&& !mentoringEventDecoder.isRefunded(receipt,
						properties.contracts().mentoringEscrowAddress(),
						BigInteger.valueOf(preparation.mentoringRefundId().orElseThrow()))) {
			throw invalidRpcResponse();
		}
		WorkRegistrationEvent workRegistrationEvent = preparation.workRegistration()
				.map(expectation -> workRegistrationEventDecoder.decode(
						receipt, properties.contracts().workRegistryAddress(), expectation))
				.orElse(null);
		return receiptTransaction.markConfirmed(
				preparation, receipt, storedConfirmationCount, now(), workRegistrationEvent);
	}

	public void reconcileConfirmedWorkRegistration(String requestId) {
		ConfirmedWorkRegistrationPreparation preparation = receiptTransaction
				.prepareConfirmedWorkRegistration(requestId, properties.chainId());
		RpcTransactionReceipt receipt = chainRpcClient.getTransactionReceipt(preparation.txHash())
				.orElseThrow(BlockchainReceiptService::invalidRpcResponse);
		if (!receipt.successful()
				|| !properties.contracts().workRegistryAddress().equalsIgnoreCase(receipt.contractAddress())
				|| receipt.blockNumber() != preparation.blockNumber()
				|| !receipt.blockHash().equalsIgnoreCase(preparation.blockHash())) {
			throw invalidRpcResponse();
		}
		long latestBlock = chainRpcClient.getLatestBlockNumber();
		if (latestBlock < receipt.blockNumber()
				|| latestBlock - receipt.blockNumber() + 1 < properties.confirmations()) {
			throw invalidRpcResponse();
		}
		WorkRegistrationEvent event = workRegistrationEventDecoder.decode(
				receipt, properties.contracts().workRegistryAddress(), preparation.expectation());
		receiptTransaction.reconcileConfirmedWorkRegistration(preparation, event);
	}

	private void verifyContract(ReceiptPreparation preparation, String actualAddress) {
		String expectedAddress = switch (preparation.requestType()) {
			case ACCRUED_REWARD, SESSION_REWARD, GAME_REWARD -> properties.contracts().crewTokenAddress();
			case WORK_REGISTRATION -> properties.contracts().workRegistryAddress();
			case MENTORING_RELEASE, MENTORING_REFUND -> properties.contracts().mentoringEscrowAddress();
			default -> throw invalidRpcResponse();
		};
		if (expectedAddress == null || !expectedAddress.equalsIgnoreCase(actualAddress)) {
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
