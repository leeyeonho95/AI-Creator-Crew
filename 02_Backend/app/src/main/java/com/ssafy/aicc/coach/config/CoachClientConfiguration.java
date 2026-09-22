package com.ssafy.aicc.coach.config;

import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * AI 가이드 설정 등록과 검증.
 *
 * <p><b>HTTP 클라이언트는 더 이상 만들지 않는다.</b> 코칭은 Ollama({@code qwen2.5:7b})를
 * 타는데 그 모델은 GPU 서버에 있고, EC2 → GPU 방향은 교육망이 막았다. 통신은 GPU 가 EC2 의
 * 큐에서 꺼내 가는 방향뿐이라 {@link com.ssafy.aicc.coach.client.CoachProxyClient} 가
 * {@code GpuQueueProbe} 로 왕복한다(`docs/코칭_큐전환_계획.md`).
 *
 * <p>클라이언트 둘({@code coachRestClient}·{@code coachLlmRestClient})을 걷어냈다. 아무도
 * 쓰지 않는 빈을 두면 다음 사람이 「HTTP 로도 되는구나」로 읽는다 — 실제로는 502 만 난다.
 *
 * <p>{@code base-url}·{@code read-timeout} 두 값은 <b>설정에 남겨 둔다.</b>
 * {@code VITE_COACH_BASE} 직통 확인과 로컬에서 ML 을 띄워 붙이는 경로가 문서에 살아 있다.
 *
 * <p><b>{@code aicc.ai.enabled} 에 묶지 않는다.</b> 태깅을 끈 환경에서도 가이드는 써야 한다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CoachProperties.class)
public class CoachClientConfiguration {

	CoachClientConfiguration(CoachProperties properties) {
		// 기동 때 한 번 본다. 큐 왕복이 0초 제한으로 돌면 매번 즉시 타임아웃이고,
		// 그 증상은 「AI 서버가 응답하지 않습니다」라서 설정 탓인 줄 모른다.
		validatePositiveDuration(properties.queueTimeout(), "COACH_QUEUE_TIMEOUT");
	}

	private static void validatePositiveDuration(Duration duration, String propertyName) {
		if (duration == null || duration.isZero() || duration.isNegative()) {
			throw new IllegalStateException(propertyName + " must be greater than zero");
		}
	}
}
