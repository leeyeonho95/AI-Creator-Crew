package com.ssafy.aicc.blockchain.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;

@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class MentoringRefundService {
	private final BlockchainRequestRepository requests;

	public MentoringRefundService(BlockchainRequestRepository requests) {
		this.requests = requests;
	}

	@Transactional
	public MentoringReleaseResult request(MentoringRefundCommand command) {
		MentoringRefundPayload payload = MentoringRefundPayload.create(command);
		String referenceId = Long.toString(payload.escrowRequestId());
		int inserted = requests.insertRequestedIfAbsent(
				payload.requestId(), BlockchainRequestType.MENTORING_REFUND.name(),
				BlockchainReferenceType.MENTORING_ESCROW.name(), referenceId,
				payload.canonicalPayload(), payload.payloadHash());
		BlockchainRequest request = requests.findByRequestId(payload.requestId())
				.orElseGet(() -> requests.findByRequestTypeAndReferenceTypeAndReferenceId(
						BlockchainRequestType.MENTORING_REFUND,
						BlockchainReferenceType.MENTORING_ESCROW, referenceId)
						.orElseThrow(BlockchainIdempotencyConflictException::new));
		MentoringRefundPayload.verify(request, command);
		return new MentoringReleaseResult(request.getRequestId(), request.getStatus(), inserted == 1);
	}
}
