package com.ssafy.aicc.evaluation.dto;

import com.ssafy.aicc.evaluation.application.ArtworkRatingView;
import com.ssafy.aicc.evaluation.rating.RatingTier;

/**
 * 작품 Rating 응답(api.md 3.1). 공통 규칙대로 ID는 문자열이다.
 *
 * <p>`rating`·`winRate`·`tier`는 경기 10회 미만이면 null이다. `measuring`이 true인 동안은 점수를
 * 공개하지 않는다(RTG-02). `rankEligible`은 20회 이상일 때만 true이며 랭킹 목록 포함 조건이다(RTG-04).
 */
public record WorkRatingResponse(
		String artworkId,
		Integer rating,
		long matchCount,
		long wins,
		long losses,
		Double winRate,
		boolean measuring,
		boolean rankEligible,
		RatingTier tier,
		String algorithmVersion
) {

	public static WorkRatingResponse from(ArtworkRatingView view) {
		return new WorkRatingResponse(
				String.valueOf(view.artworkId()),
				view.rating(),
				view.matchCount(),
				view.wins(),
				view.losses(),
				view.winRate(),
				view.measuring(),
				view.rankEligible(),
				view.tier(),
				view.algorithmVersion());
	}
}
