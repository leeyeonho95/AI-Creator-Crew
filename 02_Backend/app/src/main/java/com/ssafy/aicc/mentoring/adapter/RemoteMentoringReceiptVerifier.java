package com.ssafy.aicc.mentoring.adapter;

import java.math.BigInteger;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.mentoring.service.MentoringReceiptVerifier;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteMentoringReceiptVerifier implements MentoringReceiptVerifier {
	private final BlockchainRemoteClient blockchain;

	RemoteMentoringReceiptVerifier(BlockchainRemoteClient blockchain) {
		this.blockchain = blockchain;
	}

	@Override
	public EscrowEvidence verifyEscrow(String askerWallet, String mentorWallet, String txHash) {
		BlockchainRemoteClient.MentoringEscrowSnapshot result =
				blockchain.verifyMentoringEscrow(txHash, askerWallet, mentorWallet);
		return new EscrowEvidence(new BigInteger(result.requestId()), result.styleId(), result.price());
	}

	@Override
	public void verifyDecline(BigInteger requestId, String txHash) {
		blockchain.verifyMentoringDecline(txHash, requestId.toString());
	}
}
