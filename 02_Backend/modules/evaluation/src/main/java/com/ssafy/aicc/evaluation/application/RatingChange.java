package com.ssafy.aicc.evaluation.application;

import com.ssafy.aicc.evaluation.domain.RatingOutcome;
import com.ssafy.aicc.evaluation.rating.RatingUpdate;

/**
 * 한 작품에 적용된 Rating 변화. 검증 도구와 결과 화면이 읽는 표시용 값이다.
 * 정본은 {@code rating_history} 행이다.
 */
public record RatingChange(
		long artworkId,
		RatingOutcome outcome,
		long ratingBeforeMilli,
		long ratingAfterMilli,
		long ratingDeltaMilli,
		long kFactorMilli,
		long matchCountAfter
) {

	static RatingChange of(long artworkId, RatingOutcome outcome, RatingUpdate update) {
		return new RatingChange(
				artworkId,
				outcome,
				update.ratingBeforeMilli(),
				update.ratingAfterMilli(),
				update.ratingDeltaMilli(),
				update.kFactorMilli(),
				update.matchCountAfter()
		);
	}
}
