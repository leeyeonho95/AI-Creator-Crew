package com.ssafy.aicc.identity.outbox;

import java.time.Duration;

import org.springframework.context.ApplicationContext;

/**
 * 패키지 비공개인 {@link WalletLinkedRelay} 를 다른 패키지의 통합 테스트에서 부르게 한다.
 *
 * <p>통합 테스트는 {@code com.ssafy.aicc} 의 Testcontainers 설정을 써야 해서 그 패키지에 있다.
 * relay 를 테스트 때문에 public 으로 열지 않으려고 이 창구만 둔다. 테스트 전용이다.
 */
public final class WalletLinkedRelayTestAccess {

	private WalletLinkedRelayTestAccess() {
	}

	public static void deliverPending(ApplicationContext context) {
		context.getBean(WalletLinkedRelay.class).deliverPending();
	}

	public static Duration backoff(ApplicationContext context, int attempts) {
		return context.getBean(WalletLinkedRelay.class).backoff(attempts);
	}
}
