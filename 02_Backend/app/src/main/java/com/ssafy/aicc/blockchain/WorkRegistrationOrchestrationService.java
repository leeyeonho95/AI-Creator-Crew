package com.ssafy.aicc.blockchain;

import java.util.Optional;

import org.springframework.stereotype.Service;

import com.ssafy.aicc.artwork.service.ArtworkProvenanceService;
import com.ssafy.aicc.artwork.service.PreparedArtworkProvenance;
import com.ssafy.aicc.blockchain.application.WorkRegistrationResult;

@Service
public class WorkRegistrationOrchestrationService {
	private final WorkRegistrationRequestTransaction transaction;
	private final ArtworkProvenanceService provenanceService;

	public WorkRegistrationOrchestrationService(
			WorkRegistrationRequestTransaction transaction,
			ArtworkProvenanceService provenanceService
	) {
		this.transaction = transaction;
		this.provenanceService = provenanceService;
	}

	public Optional<WorkRegistrationResult> requestIfEligible(long artworkId) {
		if (!transaction.isEligible(artworkId)) return Optional.empty();
		PreparedArtworkProvenance provenance = provenanceService.prepare(artworkId);
		return transaction.createRequest(provenance);
	}
}
