package com.ssafy.aicc.artwork.outbox;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 작품 이벤트 relay 설정(MSA 4단계).
 *
 * <p>{@code relayEnabled} — 이 실행 파일에서 전달 worker 를 돌린다. <b>한 실행 파일에서만 켠다.</b> app 단독 배포는
 * app 이(같은 프로세스 전달), MSA 스택은 artwork-service 가(HTTP) 켜고 호스트 app 은 끈다.
 *
 * <p>{@code consumerBaseUrl} — 비어 있으면 같은 프로세스의 {@code LocalArtworkEventSink} 로 보낸다. 있으면 그 주소의
 * {@code /internal/v1/artwork-events} 로 보낸다(전환기 받는 쪽은 evaluation-service).
 *
 * @param leaseDuration 전달 중인 항목을 다른 worker 가 다시 집지 않는 시간. 연결+응답 timeout 보다 길어야 한다
 */
@ConfigurationProperties("aicc.artwork.outbox")
record ArtworkOutboxProperties(
		boolean relayEnabled,
		URI consumerBaseUrl,
		String internalApiKey,
		Duration connectTimeout,
		Duration readTimeout,
		Duration fixedDelay,
		Duration leaseDuration,
		Duration retryBaseDelay,
		Duration retryMaxDelay,
		int batchSize
) {

	ArtworkOutboxProperties {
		connectTimeout = connectTimeout == null ? Duration.ofSeconds(2) : connectTimeout;
		readTimeout = readTimeout == null ? Duration.ofSeconds(10) : readTimeout;
		fixedDelay = fixedDelay == null ? Duration.ofSeconds(2) : fixedDelay;
		leaseDuration = leaseDuration == null ? Duration.ofSeconds(30) : leaseDuration;
		retryBaseDelay = retryBaseDelay == null ? Duration.ofSeconds(5) : retryBaseDelay;
		retryMaxDelay = retryMaxDelay == null ? Duration.ofMinutes(10) : retryMaxDelay;
		batchSize = batchSize <= 0 ? 50 : batchSize;
	}

	boolean remote() {
		return consumerBaseUrl != null && !consumerBaseUrl.toString().isBlank();
	}
}
