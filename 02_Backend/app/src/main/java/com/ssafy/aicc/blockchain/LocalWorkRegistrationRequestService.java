package com.ssafy.aicc.blockchain;

import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.service.PreparedArtworkProvenance;
import com.ssafy.aicc.blockchain.application.WorkRegistrationCommand;
import com.ssafy.aicc.blockchain.application.WorkRegistrationResult;
import com.ssafy.aicc.blockchain.application.WorkRegistrationService;

@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
class LocalWorkRegistrationRequestService {
	private final WorkRegistrationRequestTransaction transaction;
	private final WorkRegistrationService registrations;

	LocalWorkRegistrationRequestService(
			WorkRegistrationRequestTransaction transaction, WorkRegistrationService registrations
	) {
		this.transaction = transaction;
		this.registrations = registrations;
	}

	@Transactional
	Optional<WorkRegistrationResult> createRequest(PreparedArtworkProvenance provenance) {
		// The candidate lock and local request insert participate in this same transaction.
		return transaction.prepareRequestSnapshot(provenance).map(payload -> registrations.request(
				new WorkRegistrationCommand(payload.artworkId(), payload.styleId(), payload.contentHash(),
						payload.metadataHash(), payload.origin(), payload.creatorAddress(), payload.metadataUri())));
	}
}
