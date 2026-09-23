package com.ssafy.aicc.identity.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.ssafy.aicc.identity.outbox.IdentityOutboxProperties;

/**
 * 가입 보상 경로가 두 개 켜지면 기동을 멈춘다. 로컬 블록체인 모드와 outbox 를 함께 켜면 같은 지갑의
 * 보상 요청이 app DB 와 Blockchain Service 두 곳에 생긴다.
 */
class SignupRewardModeGuardTest {

	private static IdentityOutboxProperties outbox(boolean walletLinkedEnabled) {
		return new IdentityOutboxProperties(
				walletLinkedEnabled, false, null, null, null, null, null, null, null, null, 0);
	}

	@Test
	void outboxAndLocalBlockchainModeCannotBothBeOn() {
		assertThatThrownBy(() -> new SignupRewardModeGuard(outbox(true), true))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void eitherModeAloneIsAllowed() {
		assertThatCode(() -> new SignupRewardModeGuard(outbox(true), false)).doesNotThrowAnyException();
		assertThatCode(() -> new SignupRewardModeGuard(outbox(false), true)).doesNotThrowAnyException();
	}
}
