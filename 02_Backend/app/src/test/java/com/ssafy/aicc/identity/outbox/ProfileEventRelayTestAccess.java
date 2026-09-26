package com.ssafy.aicc.identity.outbox;

import org.springframework.context.ApplicationContext;

/**
 * 패키지 비공개인 {@link ProfileEventRelay} 를 다른 패키지의 통합 테스트에서 부르게 한다. 테스트 전용이다.
 * 이유는 {@link WalletLinkedRelayTestAccess} 와 같다.
 */
public final class ProfileEventRelayTestAccess {

	private ProfileEventRelayTestAccess() {
	}

	public static void deliverPending(ApplicationContext context) {
		context.getBean(ProfileEventRelay.class).deliverPending();
	}
}
