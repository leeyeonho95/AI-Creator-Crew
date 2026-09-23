package com.ssafy.aicc.evaluation.game;

/**
 * 안목 게임 두 종류. 경로 조각(`/api/game/{kind}/...`)이 그대로 이 값이다.
 *
 * <p>둘은 흐름이 같다 — 판 열기 → 문제 하나 → 채점 → 다음. 다른 것은 문제를 어떻게 만들고
 * 무엇을 정답으로 보느냐뿐이라 세션·커서·집계는 한 벌로 쓴다.
 */
public enum GameKind {
	/** SC-09 두 작품 중 레이팅이 높은 쪽 고르기. */
	RATING,
	/** SC-10 프롬프트를 읽고 그 결과물 고르기. */
	PROMPT;

	public static GameKind fromPath(String value) {
		return switch (value) {
			case "rating" -> RATING;
			case "prompt" -> PROMPT;
			default -> throw new IllegalArgumentException("알 수 없는 게임 종류: " + value);
		};
	}

	public String path() {
		return name().toLowerCase();
	}
}
