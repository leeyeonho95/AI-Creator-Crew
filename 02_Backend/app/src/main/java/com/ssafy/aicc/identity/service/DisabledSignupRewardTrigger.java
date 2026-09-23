package com.ssafy.aicc.identity.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.application.SignupRewardTrigger;

/** 원격 Blockchain 연결과 Identity outbox를 모두 끈 개발 환경의 보상 경계. */
@Component
@ConditionalOnProperty(prefix = "aicc.identity.outbox", name = "wallet-linked-enabled", havingValue = "false", matchIfMissing = true)
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
class DisabledSignupRewardTrigger implements SignupRewardTrigger {
	@Override
	public void walletLinked(long userId, String walletAddress) {
		// 보상 요청은 저장하거나 발행하지 않는다.
	}
}
