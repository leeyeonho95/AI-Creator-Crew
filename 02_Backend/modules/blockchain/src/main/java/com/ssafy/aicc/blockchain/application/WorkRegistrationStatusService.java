package com.ssafy.aicc.blockchain.application;

import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;
import com.ssafy.aicc.blockchain.domain.BlockchainTransactionAttempt;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;
import com.ssafy.aicc.blockchain.repository.BlockchainTransactionAttemptRepository;

@Service
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "false",
		matchIfMissing = true)
public class WorkRegistrationStatusService {

	private final BlockchainRequestRepository requests;
	private final BlockchainTransactionAttemptRepository attempts;

	public WorkRegistrationStatusService(
			BlockchainRequestRepository requests,
			BlockchainTransactionAttemptRepository attempts
	) {
		this.requests = requests;
		this.attempts = attempts;
	}

	@Transactional(readOnly = true)
	public Optional<WorkRegistrationStatus> find(long artworkId) {
		return requests.findByRequestTypeAndReferenceTypeAndReferenceId(
				BlockchainRequestType.WORK_REGISTRATION,
				BlockchainReferenceType.ARTWORK,
				Long.toString(artworkId)
		).map(request -> {
			WorkRegistrationPayload payload = WorkRegistrationPayload.verify(request);
			BlockchainTransactionAttempt attempt = attempts
					.findTopByBlockchainRequestIdOrderByAttemptNoDesc(request.getId())
					.orElse(null);
			return new WorkRegistrationStatus(
					request.getRequestId(), request.getStatus(), payload.contentHash(), payload.metadataHash(),
					payload.metadataUri(), attempt == null ? null : attempt.getTxHash(),
					attempt == null ? null : attempt.getContractAddress(),
					attempt == null ? null : attempt.getBlockNumber(),
					attempt == null ? 0 : attempt.getConfirmationCount());
		});
	}
}
