package com.ssafy.aicc.blockchain;

import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteWorkRegistrationStatusReader implements WorkRegistrationStatusReader {
	private final BlockchainRemoteClient blockchain;

	RemoteWorkRegistrationStatusReader(BlockchainRemoteClient blockchain) {
		this.blockchain = blockchain;
	}

	@Override
	public Optional<RegistrationView> find(long artworkId) {
		return blockchain.workRegistration(artworkId).map(status -> new RegistrationView(
				status.requestId(), status.status(), status.metadataHash(), status.metadataUri(),
				status.txHash(), status.contractAddress(), status.blockNumber(), status.confirmationCount()));
	}
}
