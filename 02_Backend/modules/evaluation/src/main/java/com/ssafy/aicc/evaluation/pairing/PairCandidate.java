package com.ssafy.aicc.evaluation.pairing;

import java.time.Instant;

/**
 * 추첨 후보 작품. {@link PairCandidateSource}가 스타일 범위의 ACTIVE·비숨김 작품을 이 형태로 돌려준다.
 */
public record PairCandidate(long artworkId, long creatorId, long ratingMilli, long matchCount, Instant createdAt) {

	private static final long MILLI_PER_POINT = 1_000L;

	public PairCandidate {
		if (ratingMilli < 0) {
			throw new IllegalArgumentException("ratingMilli must not be negative");
		}
		if (matchCount < 0) {
			throw new IllegalArgumentException("matchCount must not be negative");
		}
		if (createdAt == null) {
			throw new IllegalArgumentException("createdAt must not be null");
		}
	}

	/** 다른 후보와의 점수차 절댓값(점수 단위, 0 방향 절단). */
	public long gapPointsTo(PairCandidate other) {
		return Math.abs(ratingMilli - other.ratingMilli) / MILLI_PER_POINT;
	}
}
