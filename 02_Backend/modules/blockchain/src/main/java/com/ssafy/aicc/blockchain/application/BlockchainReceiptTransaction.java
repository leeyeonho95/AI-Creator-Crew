package com.ssafy.aicc.blockchain.application;

import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;
import com.ssafy.aicc.blockchain.domain.BlockchainAttemptStatus;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;
import com.ssafy.aicc.blockchain.domain.BlockchainTransactionAttempt;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;
import com.ssafy.aicc.blockchain.repository.BlockchainTransactionAttemptRepository;

@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class BlockchainReceiptTransaction {

	private static final String TRANSACTION_REVERTED = "TRANSACTION_REVERTED";

	private final BlockchainRequestRepository requestRepository;
	private final BlockchainTransactionAttemptRepository attemptRepository;
	private final ObjectProvider<WorkRegistrationConfirmationProjection> workRegistrationProjection;
	private final ObjectProvider<WorkRegistrationConfirmationOutbox> confirmationOutbox;

	public BlockchainReceiptTransaction(
			BlockchainRequestRepository requestRepository,
			BlockchainTransactionAttemptRepository attemptRepository,
			ObjectProvider<WorkRegistrationConfirmationProjection> workRegistrationProjection,
			ObjectProvider<WorkRegistrationConfirmationOutbox> confirmationOutbox
	) {
		this.requestRepository = requestRepository;
		this.attemptRepository = attemptRepository;
		this.workRegistrationProjection = workRegistrationProjection;
		this.confirmationOutbox = confirmationOutbox;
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
		Optional<WorkRegistrationReceiptExpectation> workRegistration = Optional.empty();
		Optional<Long> mentoringReleaseId = Optional.empty();
		Optional<Long> mentoringRefundId = Optional.empty();
		if (request.getRequestType() == BlockchainRequestType.WORK_REGISTRATION) {
			WorkRegistrationPayload payload = WorkRegistrationPayload.verify(request);
			workRegistration = Optional.of(new WorkRegistrationReceiptExpectation(
					payload.artworkId(), payload.styleId(), payload.creatorAddress()));
		} else if (request.getRequestType() == BlockchainRequestType.MENTORING_RELEASE) {
			mentoringReleaseId = Optional.of(MentoringReleasePayload.verify(request).escrowRequestId());
		} else if (request.getRequestType() == BlockchainRequestType.MENTORING_REFUND) {
			mentoringRefundId = Optional.of(MentoringRefundPayload.verify(request).escrowRequestId());
		}
		return new ReceiptPreparation(
				request.getId(), attempt.getId(), requestId, request.getStatus(), attempt.getTxHash(),
				attempt.getBlockNumber(), attempt.getConfirmationCount(), request.getRequestType(),
				workRegistration, mentoringReleaseId, mentoringRefundId);
	}

	@Transactional(readOnly = true)
	public ConfirmedWorkRegistrationPreparation prepareConfirmedWorkRegistration(
			String requestId,
			long chainId
	) {
		BlockchainRequest request = findRequest(requestId);
		if (request.getStatus() != BlockchainRequestStatus.CONFIRMED
				|| request.getRequestType() != BlockchainRequestType.WORK_REGISTRATION
				|| request.getFinalAttemptId() == null
				|| request.getCompletedAt() == null) {
			throw new BlockchainSubmissionStateException("request is not a confirmed work registration");
		}
		BlockchainTransactionAttempt attempt = attemptRepository.findById(request.getFinalAttemptId())
				.orElseThrow(() -> new BlockchainSubmissionStateException("final blockchain attempt not found"));
		if (!request.getId().equals(attempt.getBlockchainRequestId())
				|| attempt.getStatus() != BlockchainAttemptStatus.CONFIRMED
				|| attempt.getChainId() != chainId
				|| attempt.getTxHash() == null
				|| attempt.getBlockNumber() == null
				|| attempt.getBlockHash() == null) {
			throw new BlockchainSubmissionStateException("confirmed work registration attempt is invalid");
		}
		WorkRegistrationPayload payload = WorkRegistrationPayload.verify(request);
		return new ConfirmedWorkRegistrationPreparation(
				request.getId(), attempt.getId(), requestId, attempt.getTxHash(), attempt.getBlockNumber(),
				attempt.getBlockHash(), request.getCompletedAt(), new WorkRegistrationReceiptExpectation(
						payload.artworkId(), payload.styleId(), payload.creatorAddress()));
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
			OffsetDateTime now,
			WorkRegistrationEvent workRegistrationEvent
	) {
		LockedReceiptEntities entities = lockAndVerify(preparation);
		if (preparation.workRegistration().isPresent()) {
			if (workRegistrationEvent == null) {
				throw new BlockchainSubmissionStateException("work registration event is required");
			}
			recordWorkRegistrationConfirmation(
					preparation.requestId(),
					preparation.workRegistration().orElseThrow().artworkId(),
					workRegistrationEvent.workId(), now);
		} else if (workRegistrationEvent != null) {
			throw new BlockchainSubmissionStateException("unexpected work registration event");
		}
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

	@Transactional
	public void reconcileConfirmedWorkRegistration(
			ConfirmedWorkRegistrationPreparation preparation,
			WorkRegistrationEvent event
	) {
		BlockchainRequest request = requestRepository.findByRequestIdForUpdate(preparation.requestId())
				.orElseThrow(() -> new BlockchainSubmissionStateException("blockchain request not found"));
		BlockchainTransactionAttempt attempt = attemptRepository.findById(preparation.attemptId())
				.orElseThrow(() -> new BlockchainSubmissionStateException("blockchain attempt not found"));
		if (!request.getId().equals(preparation.blockchainRequestId())
				|| request.getStatus() != BlockchainRequestStatus.CONFIRMED
				|| !preparation.attemptId().equals(request.getFinalAttemptId())
				|| !request.getId().equals(attempt.getBlockchainRequestId())
				|| attempt.getStatus() != BlockchainAttemptStatus.CONFIRMED
				|| !preparation.txHash().equalsIgnoreCase(attempt.getTxHash())) {
			throw new BlockchainSubmissionStateException("confirmed work registration changed during reconciliation");
		}
		recordWorkRegistrationConfirmation(
				preparation.requestId(), preparation.expectation().artworkId(),
				event.workId(), preparation.confirmedAt());
	}

	private void recordWorkRegistrationConfirmation(
			String requestId,
			long artworkId,
			BigInteger workId,
			OffsetDateTime confirmedAt
	) {
		WorkRegistrationConfirmationProjection projection = workRegistrationProjection.getIfUnique();
		WorkRegistrationConfirmationOutbox outbox = confirmationOutbox.getIfUnique();
		if ((projection == null) == (outbox == null)) {
			throw new BlockchainSubmissionStateException(
					"exactly one work registration confirmation sink must be configured");
		}
		if (projection != null) {
			projection.confirm(artworkId, workId, confirmedAt);
		} else {
			outbox.record(requestId, artworkId, workId, confirmedAt);
		}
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
			int confirmationCount,
			BlockchainRequestType requestType,
			Optional<WorkRegistrationReceiptExpectation> workRegistration,
			Optional<Long> mentoringReleaseId,
			Optional<Long> mentoringRefundId
	) {
	}

	public record ConfirmedWorkRegistrationPreparation(
			Long blockchainRequestId,
			Long attemptId,
			String requestId,
			String txHash,
			long blockNumber,
			String blockHash,
			OffsetDateTime confirmedAt,
			WorkRegistrationReceiptExpectation expectation
	) {
	}

	private record LockedReceiptEntities(
			BlockchainRequest request,
			BlockchainTransactionAttempt attempt
	) {
	}
}
