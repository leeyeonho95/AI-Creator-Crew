package com.ssafy.aicc.identityservice;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.outbox.IdentityOutboxProperties;

/**
 * Identity 서비스는 가입 보상을 outbox 로만 요청한다. Blockchain 모듈이 없어 app 의 직접 호출
 * 경로를 쓸 수 없다. outbox 를 끄면 지갑 연결은 되는데 가입 보상이 아무 데도 가지 않으므로 기동을 멈춘다.
 *
 * <p>app 을 로컬 블록체인 모드로 운영하는 동안에는 지갑 연결을 이 서비스로 보내지 않는다 — 보상 요청이
 * app DB 와 Blockchain Service 두 곳에 생긴다({@code features/identity/msa-identity-service.md} §7).
 */
@Component
class SignupRewardModeCheck {

	SignupRewardModeCheck(IdentityOutboxProperties properties) {
		if (!properties.walletLinkedEnabled()) {
			throw new IllegalStateException(
					"identity-service delivers signup rewards only through the outbox; "
							+ "set IDENTITY_OUTBOX_WALLET_LINKED_ENABLED=true");
		}
	}
}
