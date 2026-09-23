package com.ssafy.aicc.studio.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import com.ssafy.aicc.studio.service.StudioBurnVerifier;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
class DisabledStudioBurnVerifier implements StudioBurnVerifier {
	@Override
	public boolean verify(String walletAddress, String txHash, int holdAmount) {
		throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Blockchain Service is not configured");
	}
}
