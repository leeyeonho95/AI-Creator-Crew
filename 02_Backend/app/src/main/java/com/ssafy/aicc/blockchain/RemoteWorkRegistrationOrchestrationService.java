package com.ssafy.aicc.blockchain;

import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.artwork.service.ArtworkProvenanceService;
import com.ssafy.aicc.artwork.service.PreparedArtworkProvenance;
import com.ssafy.aicc.blockchain.application.WorkRegistrationCommand;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient.RequestSnapshot;

@Service
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"remote.enabled", "work-registration.enabled"}, havingValue = "true")
class RemoteWorkRegistrationOrchestrationService {
	private final WorkRegistrationRequestTransaction transaction;
	private final ArtworkProvenanceService provenanceService;
	private final BlockchainRemoteClient blockchain;

	RemoteWorkRegistrationOrchestrationService(
			WorkRegistrationRequestTransaction transaction,
			ArtworkProvenanceService provenanceService,
			BlockchainRemoteClient blockchain
	) {
		this.transaction = transaction;
		this.provenanceService = provenanceService;
		this.blockchain = blockchain;
	}

	Optional<RequestSnapshot> requestIfEligible(long artworkId) {
		if (!transaction.isEligible(artworkId)) return Optional.empty();
		if (blockchain.workRegistration(artworkId).isPresent()) return Optional.empty();
		PreparedArtworkProvenance provenance = provenanceService.prepare(artworkId);
		Optional<WorkRegistrationCommand> command = transaction.prepareRemoteCommand(provenance);
		// The Artwork transaction has committed before the cross-service HTTP call.
		return command.map(blockchain::registerWork);
	}
}
