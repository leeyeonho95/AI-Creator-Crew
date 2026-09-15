package com.ssafy.aicc.evaluation.pairing;

import java.time.Instant;
import java.util.Set;

/**
 * 한 번의 추첨 요청 문맥.
 *
 * @param sessionId       격차 템플릿의 시드. 같은 세션은 같은 위치에서 같은 구간을 얻는다
 * @param voterId         본인 작품 제외 기준
 * @param mode            후보 필터
 * @param shownArtworkIds 이 세션에 이미 노출된 작품. 다시 나오지 않는다
 * @param nextPosition    다음에 발급될 Pair의 0 기반 위치(세션 누계)
 * @param now             RECENT 필터 기준 시각
 */
public record DrawContext(
		String sessionId,
		long voterId,
		PlayMode mode,
		Set<Long> shownArtworkIds,
		int nextPosition,
		Instant now
) {

	public DrawContext {
		if (sessionId == null || sessionId.isBlank()) {
			throw new IllegalArgumentException("sessionId must not be blank");
		}
		if (mode == null) {
			throw new IllegalArgumentException("mode must not be null");
		}
		if (nextPosition < 0) {
			throw new IllegalArgumentException("nextPosition must not be negative");
		}
		if (now == null) {
			throw new IllegalArgumentException("now must not be null");
		}
		shownArtworkIds = shownArtworkIds == null ? Set.of() : Set.copyOf(shownArtworkIds);
	}
}
