package com.ssafy.aicc.blockchain;

import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.application.WorkRegistrationStatusService;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "false",
		matchIfMissing = true)
class LocalWorkRegistrationStatusReader implements WorkRegistrationStatusReader {
	private final WorkRegistrationStatusService registrations;

	LocalWorkRegistrationStatusReader(WorkRegistrationStatusService registrations) {
		this.registrations = registrations;
	}

	@Override
	public Optional<RegistrationView> find(long artworkId) {
		return registrations.find(artworkId).map(status -> new RegistrationView(
				status.requestId(), status.status().name(), status.metadataHash(), status.metadataUri(),
				status.txHash(), status.contractAddress(), status.blockNumber(), status.confirmationCount()));
	}
}
