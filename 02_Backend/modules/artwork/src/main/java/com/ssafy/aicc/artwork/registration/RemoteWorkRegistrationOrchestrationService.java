package com.ssafy.aicc.artwork.registration;

import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.artwork.service.ArtworkProvenanceService;
import com.ssafy.aicc.artwork.service.PreparedArtworkProvenance;
import com.ssafy.aicc.artwork.chain.ArtworkBlockchainClient;
import com.ssafy.aicc.artwork.chain.ArtworkBlockchainClient.RegistrationRequest;

@Service
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"remote.enabled", "work-registration.enabled"}, havingValue = "true")
class RemoteWorkRegistrationOrchestrationService {
	private final WorkRegistrationRequestTransaction transaction;
	private final ArtworkProvenanceService provenanceService;
	private final ArtworkBlockchainClient blockchain;

	RemoteWorkRegistrationOrchestrationService(
			WorkRegistrationRequestTransaction transaction,
			ArtworkProvenanceService provenanceService,
			ArtworkBlockchainClient blockchain
	) {
		this.transaction = transaction;
		this.provenanceService = provenanceService;
		this.blockchain = blockchain;
	}

	Optional<RegistrationRequest> requestIfEligible(long artworkId) {
		if (!transaction.isEligible(artworkId)) return Optional.empty();
		if (blockchain.workRegistration(artworkId).isPresent()) return Optional.empty();
		PreparedArtworkProvenance provenance = provenanceService.prepare(artworkId);
		Optional<WorkRegistrationRequest> command = transaction.prepareRegistrationRequest(provenance);
		// The Artwork transaction has committed before the cross-service HTTP call.
		return command.map(blockchain::registerWork);
	}
}
