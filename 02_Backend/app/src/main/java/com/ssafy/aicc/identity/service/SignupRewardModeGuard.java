package com.ssafy.aicc.identity.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.outbox.IdentityOutboxProperties;

/**
 * 가입 보상 경로가 두 개 켜지는 것을 기동 단계에서 막는다.
 *
 * <p>로컬 블록체인 모드는 보상 요청을 app DB 에 저장하고, outbox 는 Blockchain Service 로 보낸다.
 * 둘 다 켜면 같은 지갑의 보상 요청이 두 저장소에 생긴다.
 */
@Component
class SignupRewardModeGuard {

	SignupRewardModeGuard(
			IdentityOutboxProperties outboxProperties,
			@Value("${aicc.blockchain.enabled:false}") boolean localBlockchainEnabled
	) {
		if (outboxProperties.walletLinkedEnabled() && localBlockchainEnabled) {
			throw new IllegalStateException(
					"IDENTITY_OUTBOX_WALLET_LINKED_ENABLED and BLOCKCHAIN_ENABLED must not both be true");
		}
	}
}
