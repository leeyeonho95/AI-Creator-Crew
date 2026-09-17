package com.ssafy.aicc.blockchain.application;

import java.time.OffsetDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.domain.BlockchainTransactionAttempt;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;
import com.ssafy.aicc.blockchain.repository.BlockchainTransactionAttemptRepository;

@Service
public class BlockchainReceiptTransaction {

	private static final String TRANSACTION_REVERTED = "TRANSACTION_REVERTED";

	private final BlockchainRequestRepository requestRepository;
	private final BlockchainTransactionAttemptRepository attemptRepository;

	public BlockchainReceiptTransaction(
			BlockchainRequestRepository requestRepository,
			BlockchainTransactionAttemptRepository attemptRepository
	) {
		this.requestRepository = requestRepository;
		this.attemptRepository = attemptRepository;
	}

	@Transactional(readOnly = true)
	public ReceiptPreparation prepare(String requestId, long chainId) {
		BlockchainRequest request = findRequest(requestId);
		if (request.getStatus() != BlockchainRequestStatus.SUBMITTED
				&& request.getStatus() != BlockchainRequestStatus.CONFIRMING) {
			throw new BlockchainSubmissionStateException(
					"request is not waiting for a receipt: " + request.getStatus());
		}
		BlockchainTransactionAttempt attempt = findLatestAttempt(request.getId());
		if (attempt.getChainId() != chainId || attempt.getTxHash() == null) {
			throw new BlockchainSubmissionStateException("attempt chain or transaction hash is invalid");
		}
		return new ReceiptPreparation(
				request.getId(), attempt.getId(), requestId, request.getStatus(), attempt.getTxHash(),
				attempt.getBlockNumber(), attempt.getConfirmationCount());
	}

	@Transactional
	public BlockchainReceiptResult markPending(
			ReceiptPreparation preparation,
			RpcTransactionReceipt receipt,
			int confirmationCount
	) {
		LockedReceiptEntities entities = lockAndVerify(preparation);
		entities.attempt().markPending(
				receipt.blockNumber(), receipt.blockHash(), receipt.contractAddress(), confirmationCount);
		entities.request().markConfirming();
		return result(entities.request(), entities.attempt());
	}

	@Transactional
	public BlockchainReceiptResult markConfirmed(
			ReceiptPreparation preparation,
			RpcTransactionReceipt receipt,
			int confirmationCount,
			OffsetDateTime now
	) {
		LockedReceiptEntities entities = lockAndVerify(preparation);
		entities.attempt().markConfirmed(
				receipt.blockNumber(), receipt.blockHash(), receipt.contractAddress(), confirmationCount, now);
		entities.request().markConfirmed(entities.attempt().getId(), now);
		return result(entities.request(), entities.attempt());
	}

	@Transactional
	public BlockchainReceiptResult markVoided(
			ReceiptPreparation preparation,
			RpcTransactionReceipt receipt,
			OffsetDateTime now
	) {
		LockedReceiptEntities entities = lockAndVerify(preparation);
		entities.attempt().markVoided(
				receipt.blockNumber(), receipt.blockHash(), receipt.contractAddress(), TRANSACTION_REVERTED);
		entities.request().markVoided(now);
		return result(entities.request(), entities.attempt());
	}

	private LockedReceiptEntities lockAndVerify(ReceiptPreparation preparation) {
		BlockchainRequest request = requestRepository.findByRequestIdForUpdate(preparation.requestId())
				.orElseThrow(() -> new BlockchainSubmissionStateException("blockchain request not found"));
		BlockchainTransactionAttempt attempt = attemptRepository.findById(preparation.attemptId())
				.orElseThrow(() -> new BlockchainSubmissionStateException("blockchain attempt not found"));
		if (!request.getId().equals(preparation.blockchainRequestId())
				|| !request.getId().equals(attempt.getBlockchainRequestId())
				|| !preparation.txHash().equalsIgnoreCase(attempt.getTxHash())) {
			throw new BlockchainSubmissionStateException("receipt attempt does not match request");
		}
		if (request.getStatus() != BlockchainRequestStatus.SUBMITTED
				&& request.getStatus() != BlockchainRequestStatus.CONFIRMING) {
			throw new BlockchainSubmissionStateException(
					"request is no longer waiting for a receipt: " + request.getStatus());
		}
		return new LockedReceiptEntities(request, attempt);
	}

	private BlockchainRequest findRequest(String requestId) {
		return requestRepository.findByRequestId(requestId)
				.orElseThrow(() -> new BlockchainSubmissionStateException("blockchain request not found"));
	}

	private BlockchainTransactionAttempt findLatestAttempt(Long requestId) {
		return attemptRepository.findTopByBlockchainRequestIdOrderByAttemptNoDesc(requestId)
				.orElseThrow(() -> new BlockchainSubmissionStateException("blockchain attempt not found"));
	}

	private static BlockchainReceiptResult result(
			BlockchainRequest request,
			BlockchainTransactionAttempt attempt
	) {
		return new BlockchainReceiptResult(
				request.getRequestId(), request.getStatus(), attempt.getTxHash(),
				attempt.getBlockNumber(), attempt.getConfirmationCount());
	}

	public record ReceiptPreparation(
			Long blockchainRequestId,
			Long attemptId,
			String requestId,
			BlockchainRequestStatus status,
			String txHash,
			Long blockNumber,
			int confirmationCount
	) {
	}

	private record LockedReceiptEntities(
			BlockchainRequest request,
			BlockchainTransactionAttempt attempt
	) {
	}
}
