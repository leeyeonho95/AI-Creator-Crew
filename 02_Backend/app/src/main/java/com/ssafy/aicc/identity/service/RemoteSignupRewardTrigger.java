package com.ssafy.aicc.identity.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.identity.application.SignupRewardTrigger;

/** Transitional direct call when the wallet-linked outbox is not enabled. */
@Service
@ConditionalOnProperty(
		prefix = "aicc.identity.outbox", name = "wallet-linked-enabled", havingValue = "false", matchIfMissing = true)
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteSignupRewardTrigger implements SignupRewardTrigger {
	private static final Logger log = LoggerFactory.getLogger(RemoteSignupRewardTrigger.class);

	private final BlockchainRemoteClient blockchain;

	RemoteSignupRewardTrigger(BlockchainRemoteClient blockchain) {
		this.blockchain = blockchain;
	}

	@Override
	public void walletLinked(long userId, String walletAddress) {
		try {
			blockchain.signup(userId, walletAddress);
		} catch (RuntimeException exception) {
			// This legacy mode has no replay path. The outbox mode must be used for reliable delivery.
			log.error("가입 보상 원격 요청 실패 userId={}", userId, exception);
		}
	}
}
