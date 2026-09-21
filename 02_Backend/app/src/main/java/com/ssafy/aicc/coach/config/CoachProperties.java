package com.ssafy.aicc.coach.config;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI 가이드 프록시 설정(`docs/coaching-api.md`).
 *
 * <p><b>{@code aicc.ai}(태깅)와 묶지 않는다.</b> 주소와 키는 기본값으로 공유하지만 —
 * 같은 AI 서버다 — 태깅을 끄고 코칭만 켜는 상태가 있을 수 있어서 설정은 갈라 둔다.
 *
 * <p>읽기 시간 제한이 둘인 이유는 호출 성격이 다르기 때문이다. {@code taxonomy}·{@code assemble}
 * 은 사전을 읽거나 문자열을 잇는 일이라 빠르고, 나머지 셋은 LLM 을 탄다.
 * 하나로 묶으면 빠른 쪽이 느린 쪽에 맞춰 늘어져 장애를 늦게 알아챈다.
 */
@ConfigurationProperties("aicc.coach")
public record CoachProperties(
		URI baseUrl,
		String internalKey,
		Duration connectTimeout,
		/** LLM 을 타지 않는 호출. */
		Duration readTimeout,
		/** LLM 을 타는 호출. ML 의 {@code OLLAMA_TIMEOUT} 이 120초라 그보다 먼저 끊는다. */
		Duration llmReadTimeout
) {
}
