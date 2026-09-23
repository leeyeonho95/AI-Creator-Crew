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
		Duration llmReadTimeout,

		/**
		 * 큐 왕복 대기(`docs/코칭_큐전환_계획.md` §3-3).
		 *
		 * <p><b>코칭은 HTTP 가 아니라 큐를 탄다.</b> EC2 어디에도 Ollama 가 없고
		 * (`qwen2.5:7b` 은 GPU 서버에 있다), EC2 → GPU 방향은 교육망이 막았다.
		 * 통신은 GPU 가 큐에서 꺼내 가는 방향뿐이다.
		 *
		 * <p>위의 읽기 제한 둘은 <b>더 이상 쓰이지 않는다.</b> 지우지 않는 이유는
		 * {@code VITE_COACH_BASE} 직통 확인과 로컬에서 ML 을 띄워 붙이는 경로가
		 * 아직 문서에 남아 있기 때문이다.
		 *
		 * <p>스튜디오의 {@code probe-timeout}(5초)과 따로 둔다 — 그쪽은 살아 있는지
		 * 보는 용도라 짧아야 장애를 빨리 안다. 코칭은 실측 0.7초지만 모델이 내려가
		 * 있으면 올리는 시간이 붙는다.
		 */
		Duration queueTimeout
) {
}
