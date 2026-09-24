package com.ssafy.aicc.artwork.provenance;

import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.chain.ArtworkBlockchainClient;

/** 작품 등록 상태는 Blockchain Service 가 정본이다(결정 #36). 출처 화면은 여기서 받아 조립한다 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteWorkRegistrationStatusReader implements WorkRegistrationStatusReader {

	private final ArtworkBlockchainClient blockchain;

	RemoteWorkRegistrationStatusReader(ArtworkBlockchainClient blockchain) {
		this.blockchain = blockchain;
	}

	@Override
	public Optional<RegistrationView> find(long artworkId) {
		return blockchain.workRegistration(artworkId).map(status -> new RegistrationView(
				status.requestId(), status.status(), status.metadataHash(), status.metadataUri(),
				status.txHash(), status.contractAddress(), status.blockNumber(), status.confirmationCount()));
	}
}
