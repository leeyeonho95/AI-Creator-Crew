package com.ssafy.aicc.mentoring.adapter;

import java.math.BigInteger;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import com.ssafy.aicc.mentoring.service.MentoringReceiptVerifier;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
class DisabledMentoringReceiptVerifier implements MentoringReceiptVerifier {
	@Override
	public EscrowEvidence verifyEscrow(String askerWallet, String mentorWallet, String txHash) {
		throw unavailable();
	}

	@Override
	public void verifyDecline(BigInteger requestId, String txHash) {
		throw unavailable();
	}

	private ResponseStatusException unavailable() {
		return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Blockchain Service is not configured");
	}
}
