package com.ssafy.aicc.blockchain.api;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.domain.BlockchainTransactionAttempt;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;
import com.ssafy.aicc.blockchain.repository.BlockchainTransactionAttemptRepository;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
class BlockchainRequestQuery {
	private final BlockchainRequestRepository requests;
	private final BlockchainTransactionAttemptRepository attempts;

	BlockchainRequestQuery(
			BlockchainRequestRepository requests,
			BlockchainTransactionAttemptRepository attempts
	) {
		this.requests = requests;
		this.attempts = attempts;
	}

	@Transactional(readOnly = true)
	public BlockchainRequestResponse find(String requestId, boolean created) {
		BlockchainRequest request = requests.findByRequestId(requestId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		BlockchainTransactionAttempt attempt = attempts
				.findTopByBlockchainRequestIdOrderByAttemptNoDesc(request.getId())
				.orElse(null);
		return new BlockchainRequestResponse(
				request.getRequestId(), request.getRequestType(), request.getReferenceType(),
				request.getReferenceId(), request.getStatus(), created,
				attempt == null ? null : attempt.getTxHash(),
				attempt == null ? null : attempt.getErrorCode(),
				attempt == null ? null : attempt.getBlockNumber(),
				attempt == null ? 0 : attempt.getConfirmationCount(),
				request.getCompletedAt());
	}

	@Transactional(readOnly = true)
	public Map<String, String> confirmedRewardHashes(List<String> requestIds) {
		if (requestIds == null || requestIds.isEmpty() || requestIds.size() > 50
				|| requestIds.stream().anyMatch(id -> id == null
						|| !id.matches("reward:(session|game):[1-9][0-9]*"))) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
					"1 to 50 reward request IDs are required");
		}
		List<BlockchainRequest> confirmed = requests.findByRequestIdIn(requestIds).stream()
				.filter(request -> request.getStatus() == BlockchainRequestStatus.CONFIRMED)
				.filter(request -> request.getFinalAttemptId() != null)
				.toList();
		Map<Long, String> hashesByAttempt = new HashMap<>();
		attempts.findAllById(confirmed.stream().map(BlockchainRequest::getFinalAttemptId).toList())
				.forEach(attempt -> hashesByAttempt.put(attempt.getId(), attempt.getTxHash()));
		Map<String, String> result = new HashMap<>();
		for (BlockchainRequest request : confirmed) {
			String txHash = hashesByAttempt.get(request.getFinalAttemptId());
			if (txHash != null) result.put(request.getRequestId(), txHash);
		}
		return result;
	}
}
