package com.ssafy.aicc.blockchain.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;
import com.ssafy.aicc.blockchain.repository.BlockchainTransactionAttemptRepository;

/**
 * {@link DefaultSessionRewardService} 와 같은 골격이다 — 먼저 넣어 보고(insert-if-absent),
 * 이미 있으면 읽어서 <b>같은 입력이 맞는지 검증</b>한 뒤 상태를 돌려준다.
 *
 * <p>순서가 중요하다. 읽고 나서 넣으면 동시에 들어온 두 요청이 둘 다 「없다」를 보고 둘 다 넣으려
 * 한다. 넣기를 먼저 하면 unique 제약이 한쪽을 떨어뜨리고, 떨어진 쪽은 이미 있는 행을 읽는다.
 */
@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class DefaultGameRewardService implements GameRewardService {

	private final BlockchainRequestRepository blockchainRequestRepository;
	private final BlockchainTransactionAttemptRepository attemptRepository;

	public DefaultGameRewardService(
			BlockchainRequestRepository blockchainRequestRepository,
			BlockchainTransactionAttemptRepository attemptRepository
	) {
		this.blockchainRequestRepository = blockchainRequestRepository;
		this.attemptRepository = attemptRepository;
	}

	@Override
	@Transactional
	public GameRewardResult request(long claimId, String walletAddress, int amountTokens) {
		GameRewardPayload payload = GameRewardPayload.create(claimId, walletAddress, amountTokens);

		int inserted = blockchainRequestRepository.insertRequestedIfAbsent(
				payload.requestId(),
				BlockchainRequestType.GAME_REWARD.name(),
				BlockchainReferenceType.REWARD_CLAIM.name(),
				String.valueOf(payload.claimId()),
				payload.canonicalPayload(),
				payload.payloadHash()
		);

		BlockchainRequest request = blockchainRequestRepository.findByRequestId(payload.requestId())
				.orElseGet(() -> blockchainRequestRepository
						.findByRequestTypeAndReferenceTypeAndReferenceId(
								BlockchainRequestType.GAME_REWARD,
								BlockchainReferenceType.REWARD_CLAIM,
								String.valueOf(payload.claimId()))
						.orElseThrow(BlockchainIdempotencyConflictException::new));

		// 같은 claimId 를 다른 금액·다른 주소로 다시 요청하면 여기서 걸린다.
		// 금액이 canonical payload 에 들어 있어 해시가 어긋나기 때문이다.
		GameRewardPayload.verify(request, claimId, walletAddress, amountTokens);

		return new GameRewardResult(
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
