package com.ssafy.aicc.blockchain.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;

/**
 * 소급 지급을 위해 거절된 요청을 다시 여는 트랜잭션.
 *
 * <p>여는 것과 보내는 것을 나눈다. listener 호출을 트랜잭션 안에 두면 외부 지연이 행 잠금을
 * 그대로 붙잡는다 — {@link BlockchainSubmissionTransaction} 이 같은 이유로 같은 모양이다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class RewardBackfillTransaction {

	private final BlockchainRequestRepository requestRepository;

	public RewardBackfillTransaction(BlockchainRequestRepository requestRepository) {
		this.requestRepository = requestRepository;
	}

	/**
	 * @return 다시 열었으면 {@code true}. 이미 다른 곳에서 상태가 바뀌었으면 {@code false}
	 */
	@Transactional
	public boolean reopen(String requestId) {
		BlockchainRequest request = requestRepository.findByRequestIdForUpdate(requestId)
				.orElseThrow(() -> new BlockchainSubmissionStateException(
						"request not found: " + requestId));

		// 고른 시점과 여는 시점 사이에 누가 손댔을 수 있다. 상태를 다시 본다.
		if (request.getStatus() != BlockchainRequestStatus.REJECTED) {
			return false;
		}
		request.reopen();
		return true;
	}
}
