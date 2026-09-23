package com.ssafy.aicc.artwork.outbox;

import org.springframework.context.ApplicationContext;

/** 패키지 비공개인 {@link ArtworkEventRelay} 를 다른 패키지의 통합 테스트에서 부르게 한다. 테스트 전용이다 */
public final class ArtworkEventRelayTestAccess {

	private ArtworkEventRelayTestAccess() {
	}

	public static void deliverPending(ApplicationContext context) {
		context.getBean(ArtworkEventRelay.class).deliverPending();
	}
}
