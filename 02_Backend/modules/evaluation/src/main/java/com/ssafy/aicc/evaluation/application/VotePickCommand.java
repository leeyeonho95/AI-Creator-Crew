package com.ssafy.aicc.evaluation.application;

/**
 * 투표 제출 요청. {@code pairId}가 곧 1회용 token이다.
 *
 * @param elapsedMs 화면에 Pair가 보인 뒤 선택까지 걸린 시간. 어뷰징 판정(QLT-04)의 원자료이며 null을 허용한다
 */
public record VotePickCommand(
		String sessionId,
		long voterId,
		String pairId,
		long winnerArtworkId,
		Integer elapsedMs
) {

	private static final int MAX_ELAPSED_MS = 600_000;

	public VotePickCommand {
		if (sessionId == null || sessionId.isBlank()) {
			throw new IllegalArgumentException("sessionId must not be blank");
		}
		if (pairId == null || pairId.isBlank()) {
			throw new IllegalArgumentException("pairId must not be blank");
		}
		if (voterId <= 0) {
			throw new IllegalArgumentException("voterId must be positive");
		}
		if (winnerArtworkId <= 0) {
			throw new IllegalArgumentException("winnerArtworkId must be positive");
		}
		if (elapsedMs != null && (elapsedMs < 0 || elapsedMs > MAX_ELAPSED_MS)) {
			throw new IllegalArgumentException("elapsedMs must be within [0, " + MAX_ELAPSED_MS + "]");
		}
	}
}
