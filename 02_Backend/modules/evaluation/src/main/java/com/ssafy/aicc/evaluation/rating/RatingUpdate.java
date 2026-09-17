package com.ssafy.aicc.evaluation.rating;

/**
 * 한 작품에 적용된 Rating 변화. rating_history 한 행과 1:1로 대응한다.
 * delta는 하한 clamp를 적용한 뒤의 실제 변화량이므로 항상 {@code after - before}다.
 */
public record RatingUpdate(
		long ratingBeforeMilli,
		long ratingAfterMilli,
		long ratingDeltaMilli,
		long kFactorMilli,
		long matchCountBefore
) {

	public RatingUpdate {
		if (ratingAfterMilli - ratingBeforeMilli != ratingDeltaMilli) {
			throw new IllegalArgumentException("ratingDeltaMilli must equal after - before");
		}
	}

	public long matchCountAfter() {
		return matchCountBefore + 1;
	}

	public RatingState after() {
		return new RatingState(ratingAfterMilli, matchCountAfter());
	}
}
