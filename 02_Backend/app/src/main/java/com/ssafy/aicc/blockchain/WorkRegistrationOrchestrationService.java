package com.ssafy.aicc.blockchain;

import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import com.ssafy.aicc.artwork.service.ArtworkProvenanceService;
import com.ssafy.aicc.artwork.service.PreparedArtworkProvenance;
import com.ssafy.aicc.blockchain.application.WorkRegistrationResult;

@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class WorkRegistrationOrchestrationService {
	private final WorkRegistrationRequestTransaction transaction;
	private final LocalWorkRegistrationRequestService localRequests;
	private final ArtworkProvenanceService provenanceService;

	public WorkRegistrationOrchestrationService(
			WorkRegistrationRequestTransaction transaction,
			LocalWorkRegistrationRequestService localRequests,
			ArtworkProvenanceService provenanceService
	) {
		this.transaction = transaction;
		this.localRequests = localRequests;
		this.provenanceService = provenanceService;
	}

	public Optional<WorkRegistrationResult> requestIfEligible(long artworkId) {
		if (!transaction.isEligible(artworkId)) return Optional.empty();
		PreparedArtworkProvenance provenance = provenanceService.prepare(artworkId);
		return localRequests.createRequest(provenance);
	}
}
