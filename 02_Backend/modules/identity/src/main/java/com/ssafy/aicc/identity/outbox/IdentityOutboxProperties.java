package com.ssafy.aicc.identity.outbox;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Identity outbox 설정.
 *
 * <p>지갑 연결은 <b>늘</b> {@code identity.wallet-linked.v1} 을 기록한다. 가입 보상은 이 이벤트로만 간다 —
 * 원격 직접 호출이나 "보상 없음" 모드를 두면 실패·설정 누락 때 보상이 조용히 사라진다.
 *
 * <p>{@code relayEnabled} — 이 실행 파일에서 전달 worker 를 돌린다. <b>한 실행 파일에서만 켠다.</b>
 * 전환기에는 identity-service 에서 켠다({@code features/identity/msa-identity-service.md} §4.1).
 * 아무 데서도 켜지 않으면 이벤트는 PENDING 으로 남았다가 relay 를 켜는 순간 나간다.
 *
 * <p>{@code profileRelayEnabled} — {@code user-created}·{@code profile-changed} 를 사용자 읽기 모델
 * ({@code profileConsumerBaseUrl} 의 {@code POST /internal/v1/identity-events}) 으로 보낸다. 가입 보상 relay 와
 * 따로 켠다. 받는 쪽이 여럿이면 {@code profileConsumers} 에 이름과 주소를 적는다(3b 부터 app 과
 * artwork-service). 비어 있으면 {@code profileConsumerBaseUrl} 하나를 {@code app} 이라는 이름으로 쓴다.
 *
 * @param blockchainBaseUrl Blockchain Service 내부 주소. 가입 보상 수신부가 거기 있다
 * @param leaseDuration     전달 중인 항목을 다른 worker 가 다시 집지 않는 시간. 연결+응답 timeout 보다 길어야 한다
 * @param retryBaseDelay    첫 재시도 간격. 실패할 때마다 두 배로 늘어 {@code retryMaxDelay} 에서 멈춘다
 */
@ConfigurationProperties("aicc.identity.outbox")
public record IdentityOutboxProperties(
		boolean relayEnabled,
		URI blockchainBaseUrl,
		boolean profileRelayEnabled,
		URI profileConsumerBaseUrl,
		Map<String, URI> profileConsumers,
		String internalApiKey,
		Duration connectTimeout,
		Duration readTimeout,
		Duration fixedDelay,
		Duration leaseDuration,
		Duration retryBaseDelay,
		Duration retryMaxDelay,
		int batchSize
) {

	/** 수신처 이름 → 주소. 이름은 전달 상태 표의 {@code consumer} 로 남으니 바꾸지 않는다 */
	public Map<String, URI> effectiveProfileConsumers() {
		if (profileConsumers != null && !profileConsumers.isEmpty()) {
			return new LinkedHashMap<>(profileConsumers);
		}
		Map<String, URI> single = new LinkedHashMap<>();
		single.put("app", profileConsumerBaseUrl);
		return single;
	}
}
