package com.ssafy.aicc.blockchain.application;

import java.time.OffsetDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;
import com.ssafy.aicc.blockchain.domain.BlockchainTransactionAttempt;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;
import com.ssafy.aicc.blockchain.repository.BlockchainTransactionAttemptRepository;

@Service
public class BlockchainSubmissionTransaction {

	private final BlockchainRequestRepository requestRepository;
	private final BlockchainTransactionAttemptRepository attemptRepository;

	public BlockchainSubmissionTransaction(
			BlockchainRequestRepository requestRepository,
			BlockchainTransactionAttemptRepository attemptRepository
	) {
		this.requestRepository = requestRepository;
		this.attemptRepository = attemptRepository;
	}

	@Transactional
	public AccruedRewardPreparation prepareAccruedReward(String requestId, long chainId) {
		BlockchainRequest request = findRequestForUpdate(requestId);
		if (request.getRequestType() != BlockchainRequestType.ACCRUED_REWARD
				|| request.getReferenceType() != BlockchainReferenceType.WALLET) {
			throw new BlockchainSubmissionStateException("request is not an accrued reward");
		}
		if (request.getStatus() != BlockchainRequestStatus.REQUESTED) {
			throw new BlockchainSubmissionStateException(
					"request is not ready for submission: " + request.getStatus());
		}
		AccruedRewardPayload payload = AccruedRewardPayload.verify(request);

		int attemptNo = attemptRepository
				.findTopByBlockchainRequestIdOrderByAttemptNoDesc(request.getId())
				.map(attempt -> attempt.getAttemptNo() + 1)
				.orElse(1);
		BlockchainTransactionAttempt attempt = attemptRepository.save(
				BlockchainTransactionAttempt.create(request.getId(), attemptNo, chainId));
		request.beginSubmission();

		return new AccruedRewardPreparation(
				request.getId(),
				attempt.getId(),
				request.getRequestId(),
				payload.walletAddress(),
				payload.amount()
		);
	}

	@Transactional
	public SessionRewardPreparation prepareSessionReward(String requestId, long chainId) {
		BlockchainRequest request = findRequestForUpdate(requestId);
		if (request.getRequestType() != BlockchainRequestType.SESSION_REWARD
				|| request.getReferenceType() != BlockchainReferenceType.REWARD_CLAIM) {
			throw new BlockchainSubmissionStateException("request is not a session reward");
		}
		if (request.getStatus() != BlockchainRequestStatus.REQUESTED) {
			throw new BlockchainSubmissionStateException(
					"request is not ready for submission: " + request.getStatus());
		}
		SessionRewardPayload payload = SessionRewardPayload.verify(request);

		int attemptNo = attemptRepository
				.findTopByBlockchainRequestIdOrderByAttemptNoDesc(request.getId())
				.map(attempt -> attempt.getAttemptNo() + 1)
				.orElse(1);
		BlockchainTransactionAttempt attempt = attemptRepository.save(
				BlockchainTransactionAttempt.create(request.getId(), attemptNo, chainId));
		request.beginSubmission();

		return new SessionRewardPreparation(
				request.getId(),
				attempt.getId(),
				request.getRequestId(),
				payload.walletAddress(),
				payload.claimId(),
				payload.completedPairs()
		);
	}

	@Transactional
	public WorkRegistrationPreparation prepareWorkRegistration(String requestId, long chainId) {
		BlockchainRequest request = findRequestForUpdate(requestId);
		if (request.getRequestType() != BlockchainRequestType.WORK_REGISTRATION
				|| request.getReferenceType() != BlockchainReferenceType.ARTWORK) {
			throw new BlockchainSubmissionStateException("request is not a work registration");
		}
		if (request.getStatus() != BlockchainRequestStatus.REQUESTED) {
			throw new BlockchainSubmissionStateException(
					"request is not ready for submission: " + request.getStatus());
		}
		WorkRegistrationPayload payload = WorkRegistrationPayload.verify(request);
		int attemptNo = attemptRepository
				.findTopByBlockchainRequestIdOrderByAttemptNoDesc(request.getId())
				.map(attempt -> attempt.getAttemptNo() + 1)
				.orElse(1);
		BlockchainTransactionAttempt attempt = attemptRepository.save(
				BlockchainTransactionAttempt.create(request.getId(), attemptNo, chainId));
		request.beginSubmission();
		return new WorkRegistrationPreparation(
				request.getId(), attempt.getId(), request.getRequestId(), payload.styleId(),
				"0x" + payload.contentHash(), "0x" + payload.metadataHash(), payload.origin(),
				payload.creatorAddress(), payload.metadataUri());
	}

	@Transactional
	public void markSubmitted(SubmissionPreparation preparation, String txHash, OffsetDateTime now) {
		BlockchainRequest request = findRequestForUpdate(preparation.requestId());
		BlockchainTransactionAttempt attempt = findAttempt(preparation.attemptId());
		verifyOwnership(request, attempt, preparation);
		attempt.markSubmitted(txHash, now);
		request.markSubmitted();
	}

	@Transactional
	public void markRejected(SubmissionPreparation preparation, String errorCode, OffsetDateTime now) {
		BlockchainRequest request = findRequestForUpdate(preparation.requestId());
		BlockchainTransactionAttempt attempt = findAttempt(preparation.attemptId());
		verifyOwnership(request, attempt, preparation);
		attempt.markRejected(errorCode);
		request.markRejected(now);
	}

	@Transactional
	public void markUnknown(SubmissionPreparation preparation, String errorCode) {
		BlockchainRequest request = findRequestForUpdate(preparation.requestId());
		BlockchainTransactionAttempt attempt = findAttempt(preparation.attemptId());
		verifyOwnership(request, attempt, preparation);
		attempt.markUnknown(errorCode);
		request.markUnknown();
	}

	private BlockchainRequest findRequestForUpdate(String requestId) {
		return requestRepository.findByRequestIdForUpdate(requestId)
				.orElseThrow(() -> new BlockchainSubmissionStateException("blockchain request not found"));
	}

	private BlockchainTransactionAttempt findAttempt(Long attemptId) {
		return attemptRepository.findById(attemptId)
				.orElseThrow(() -> new BlockchainSubmissionStateException("blockchain attempt not found"));
	}

	private static void verifyOwnership(
			BlockchainRequest request,
			BlockchainTransactionAttempt attempt,
			SubmissionPreparation preparation
	) {
		if (!request.getId().equals(preparation.blockchainRequestId())
				|| !request.getId().equals(attempt.getBlockchainRequestId())) {
			throw new BlockchainSubmissionStateException("attempt does not belong to request");
		}
	}

	public sealed interface SubmissionPreparation permits AccruedRewardPreparation, SessionRewardPreparation,
			WorkRegistrationPreparation {
		Long blockchainRequestId();

		Long attemptId();

		String requestId();
	}

	public record AccruedRewardPreparation(
			Long blockchainRequestId,
			Long attemptId,
			String requestId,
			String walletAddress,
			String amount
	) implements SubmissionPreparation {
	}

	public record SessionRewardPreparation(
			Long blockchainRequestId,
			Long attemptId,
			String requestId,
			String walletAddress,
			Long claimId,
			Integer completedPairs
	) implements SubmissionPreparation {
	}

	public record WorkRegistrationPreparation(
			Long blockchainRequestId,
			Long attemptId,
			String requestId,
			int styleId,
			String contentHash,
			String metadataHash,
			String origin,
			String creatorAddress,
			String metadataUri
	) implements SubmissionPreparation {
	}
}
