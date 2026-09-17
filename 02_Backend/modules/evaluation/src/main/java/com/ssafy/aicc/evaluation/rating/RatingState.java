package com.ssafy.aicc.evaluation.rating;

/**
 * 한 작품의 계산 입력 상태. Rating은 1/1000 단위 정수, matchCount는 이 경기 이전까지의 경기 수다.
 */
public record RatingState(long ratingMilli, long matchCount) {

	public RatingState {
		if (ratingMilli < 0) {
			throw new IllegalArgumentException("ratingMilli must not be negative");
		}
		if (matchCount < 0) {
			throw new IllegalArgumentException("matchCount must not be negative");
		}
	}
}
