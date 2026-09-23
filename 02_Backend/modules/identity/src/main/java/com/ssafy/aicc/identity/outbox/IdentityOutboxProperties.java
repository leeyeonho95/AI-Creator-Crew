package com.ssafy.aicc.identity.outbox;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Identity outbox 설정. 두 스위치는 따로 켠다.
 *
 * <ul>
 *   <li>{@code walletLinkedEnabled} — 지갑 연결 때 {@code identity.wallet-linked.v1} 을 기록한다.
 *       켜면 가입 보상을 원격으로 직접 부르지 않고 이 이벤트로 넘긴다. 지갑 연결을 처리하는 모든
 *       실행 파일에 같은 값을 준다</li>
 *   <li>{@code relayEnabled} — 이 실행 파일에서 전달 worker 를 돌린다. <b>한 실행 파일에서만 켠다.</b>
 *       전환기에는 identity-service 에서 켠다({@code features/identity/msa-identity-service.md} §4.1)</li>
 * </ul>
 *
 * @param blockchainBaseUrl Blockchain Service 내부 주소. 가입 보상 수신부가 거기 있다
 * @param leaseDuration     전달 중인 항목을 다른 worker 가 다시 집지 않는 시간. 연결+응답 timeout 보다 길어야 한다
 * @param retryBaseDelay    첫 재시도 간격. 실패할 때마다 두 배로 늘어 {@code retryMaxDelay} 에서 멈춘다
 */
@ConfigurationProperties("aicc.identity.outbox")
public record IdentityOutboxProperties(
		boolean walletLinkedEnabled,
		boolean relayEnabled,
		URI blockchainBaseUrl,
		String internalApiKey,
		Duration connectTimeout,
		Duration readTimeout,
		Duration fixedDelay,
		Duration leaseDuration,
		Duration retryBaseDelay,
		Duration retryMaxDelay,
		int batchSize
) {
}
