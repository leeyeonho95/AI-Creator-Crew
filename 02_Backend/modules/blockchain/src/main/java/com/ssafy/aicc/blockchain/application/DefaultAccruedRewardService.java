package com.ssafy.aicc.blockchain.application;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;

@Service
public class DefaultAccruedRewardService implements AccruedRewardService {

	private final BlockchainRequestRepository blockchainRequestRepository;

	public DefaultAccruedRewardService(BlockchainRequestRepository blockchainRequestRepository) {
		this.blockchainRequestRepository = blockchainRequestRepository;
	}

	@Override
	@Transactional
	public AccruedRewardResult requestSignupReward(Long userId, String walletAddress) {
		if (userId == null || userId <= 0) {
			throw new IllegalArgumentException("userId must be greater than zero");
		}

		AccruedRewardPayload payload = AccruedRewardPayload.create(walletAddress);

		int inserted = blockchainRequestRepository.insertRequestedIfAbsent(
				payload.requestId(),
				BlockchainRequestType.ACCRUED_REWARD.name(),
				BlockchainReferenceType.WALLET.name(),
				payload.walletAddress(),
				payload.canonicalPayload(),
				payload.payloadHash()
		);

		BlockchainRequest request = blockchainRequestRepository.findByRequestId(payload.requestId())
				.orElseGet(() -> blockchainRequestRepository
						.findByRequestTypeAndReferenceTypeAndReferenceId(
								BlockchainRequestType.ACCRUED_REWARD,
								BlockchainReferenceType.WALLET,
								payload.walletAddress())
						.orElseThrow(BlockchainIdempotencyConflictException::new));

		AccruedRewardPayload.verify(request);

		return new AccruedRewardResult(
				request.getId(),
				request.getRequestId(),
				request.getStatus(),
				inserted == 1
		);
	}

}
