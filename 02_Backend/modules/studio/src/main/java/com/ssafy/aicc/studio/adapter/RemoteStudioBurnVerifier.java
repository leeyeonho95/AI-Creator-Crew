package com.ssafy.aicc.studio.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.studio.service.StudioBurnVerifier;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteStudioBurnVerifier implements StudioBurnVerifier {

	private final StudioBlockchainClient blockchain;

	RemoteStudioBurnVerifier(StudioBlockchainClient blockchain) {
		this.blockchain = blockchain;
	}

	@Override
	public boolean verify(String walletAddress, String txHash, int holdAmount) {
		return blockchain.verifyStudioBurn(txHash, walletAddress, holdAmount);
	}
}
