package com.ssafy.aicc.blockchain.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;
import com.ssafy.aicc.blockchain.repository.BlockchainTransactionAttemptRepository;

@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class DefaultSessionRewardService implements SessionRewardService {

	private final BlockchainRequestRepository blockchainRequestRepository;
	private final BlockchainTransactionAttemptRepository attemptRepository;

	public DefaultSessionRewardService(
			BlockchainRequestRepository blockchainRequestRepository,
			BlockchainTransactionAttemptRepository attemptRepository
	) {
		this.blockchainRequestRepository = blockchainRequestRepository;
		this.attemptRepository = attemptRepository;
	}

	@Override
	@Transactional
	public SessionRewardResult request(long claimId, String walletAddress, int completedPairs) {
		SessionRewardPayload payload = SessionRewardPayload.create(claimId, walletAddress, completedPairs);

		int inserted = blockchainRequestRepository.insertRequestedIfAbsent(
				payload.requestId(),
				BlockchainRequestType.SESSION_REWARD.name(),
				BlockchainReferenceType.REWARD_CLAIM.name(),
				String.valueOf(payload.claimId()),
				payload.canonicalPayload(),
				payload.payloadHash()
		);

		BlockchainRequest request = blockchainRequestRepository.findByRequestId(payload.requestId())
				.orElseGet(() -> blockchainRequestRepository
						.findByRequestTypeAndReferenceTypeAndReferenceId(
								BlockchainRequestType.SESSION_REWARD,
								BlockchainReferenceType.REWARD_CLAIM,
								String.valueOf(payload.claimId()))
						.orElseThrow(BlockchainIdempotencyConflictException::new));

		SessionRewardPayload.verify(request, claimId, walletAddress, completedPairs);

		return new SessionRewardResult(
				request.getId(),
				request.getRequestId(),
				request.getStatus(),
				inserted == 1,
				latestErrorCode(request.getId())
		);
	}

	private String latestErrorCode(Long blockchainRequestId) {
		return attemptRepository.findTopByBlockchainRequestIdOrderByAttemptNoDesc(blockchainRequestId)
				.map(attempt -> attempt.getErrorCode())
				.orElse(null);
	}
}
