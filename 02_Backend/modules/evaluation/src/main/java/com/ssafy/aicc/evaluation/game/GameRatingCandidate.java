package com.ssafy.aicc.evaluation.game;

/**
 * 레이팅 게임에 낼 수 있는 작품 하나.
 *
 * <p>{@link com.ssafy.aicc.evaluation.pairing.PairCandidate} 를 그대로 쓰지 않는다. 그쪽은
 * 화풍별로 질의하는 구조라 화풍을 안 들고 있는데, 게임은 화면이 화풍을 안 고르므로 한 번에 다
 * 받아 와서 여기서 화풍별로 나눠야 한다.
 *
 * @param ratingMilli 1/1000 단위 정수 레이팅. 1842.375 → 1842375
 */
public record GameRatingCandidate(long artworkId, long styleTagId, long ratingMilli) {

	private static final long MILLI_PER_POINT = 1_000L;

	public GameRatingCandidate {
		if (ratingMilli < 0) {
			throw new IllegalArgumentException("ratingMilli must not be negative");
		}
	}

	/** 화면에 보여줄 점수 단위 레이팅. 0 방향 절단이라 1842375 → 1842. */
	public long ratingPoints() {
		return ratingMilli / MILLI_PER_POINT;
	}

	/** 다른 후보와의 점수차 절댓값(점수 단위, 0 방향 절단). */
	public long gapPointsTo(GameRatingCandidate other) {
		return Math.abs(ratingMilli - other.ratingMilli) / MILLI_PER_POINT;
	}
}
