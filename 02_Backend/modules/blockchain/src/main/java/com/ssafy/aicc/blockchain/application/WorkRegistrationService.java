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
public class WorkRegistrationService {
	private final BlockchainRequestRepository requests;

	public WorkRegistrationService(BlockchainRequestRepository requests) {
		this.requests = requests;
	}

	@Transactional
	public WorkRegistrationResult request(WorkRegistrationCommand command) {
		WorkRegistrationPayload payload = WorkRegistrationPayload.create(command);
		String referenceId = Long.toString(payload.artworkId());
		int inserted = requests.insertRequestedIfAbsent(
				payload.requestId(), BlockchainRequestType.WORK_REGISTRATION.name(),
				BlockchainReferenceType.ARTWORK.name(), referenceId,
				payload.canonicalPayload(), payload.payloadHash());
		BlockchainRequest request = requests.findByRequestId(payload.requestId())
				.orElseGet(() -> requests.findByRequestTypeAndReferenceTypeAndReferenceId(
						BlockchainRequestType.WORK_REGISTRATION,
						BlockchainReferenceType.ARTWORK, referenceId)
						.orElseThrow(BlockchainIdempotencyConflictException::new));
		WorkRegistrationPayload.verify(request, command);
		return new WorkRegistrationResult(
				request.getId(), request.getRequestId(), request.getStatus(), inserted == 1);
	}
}
