package com.ssafy.aicc.artwork.config;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("aicc.ai")
public record AiAnalysisProperties(
		boolean enabled,
		URI baseUrl,
		String internalKey,
		Duration connectTimeout,
		Duration readTimeout,
		boolean allowMockResults,
		/**
		 * 유해성 심사기가 <b>없거나 실패했을 때</b> 사람이 보게 할 것인가.
		 *
		 * <p>{@code true}(기본) — 못 했으면 검수 대기로 보낸다. 유해물을 놓치지 않는 쪽이다.
		 *
		 * <p>{@code false} — 못 한 것은 <b>판정을 안 한 것</b>으로 보고 통과시킨다.
		 * 심사기가 아예 없는 환경을 위한 값이다. 지금 EC2 의 ml 은 {@code TAG_ENGINE=clip}
		 * 이라 심사기가 없고, 응답이 매번 이렇게 온다 —
		 * {@code "error": "no moderator in this engine (use engine=hybrid)"}.
		 * 그걸 「의심스럽다」로 읽으면 <b>올라오는 작품이 전부 검수 대기에 쌓인다.</b>
		 * 2026-09-24 prod 에서 실제로 그랬다(작품 616, 태그 0개, 상세 404).
		 *
		 * <p><b>끄는 것은 게이트를 여는 결정이다.</b> 심사기를 붙이면 다시 켜야 한다.
		 */
		boolean moderationRequired,
		Vocabulary vocabulary
) {
	public record Vocabulary(
			boolean syncEnabled,
			Duration syncDelay,
			Duration initialDelay
	) {
	}
}
