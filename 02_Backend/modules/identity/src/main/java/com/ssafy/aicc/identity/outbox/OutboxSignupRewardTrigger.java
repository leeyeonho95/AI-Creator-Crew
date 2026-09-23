package com.ssafy.aicc.identity.outbox;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.application.SignupRewardTrigger;

/**
 * outbox 모드의 가입 보상. 할 일이 없다 — {@code WalletLinkService} 가 지갑 연결과 같은 트랜잭션에서
 * {@code identity.wallet-linked.v1} 을 이미 기록했고, {@link WalletLinkedRelay} 가 보낸다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.identity.outbox", name = "wallet-linked-enabled", havingValue = "true")
class OutboxSignupRewardTrigger implements SignupRewardTrigger {

	@Override
	public void walletLinked(long userId, String walletAddress) {
		// 이벤트는 커밋된 트랜잭션 안에 있다. 여기서 원격을 부르면 같은 보상을 두 번 요청하게 된다.
	}
}
