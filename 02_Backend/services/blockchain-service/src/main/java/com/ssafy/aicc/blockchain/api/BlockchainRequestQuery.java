package com.ssafy.aicc.blockchain.api;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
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
}
