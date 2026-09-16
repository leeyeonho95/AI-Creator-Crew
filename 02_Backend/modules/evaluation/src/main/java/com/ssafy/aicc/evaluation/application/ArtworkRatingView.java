package com.ssafy.aicc.evaluation.application;

import com.ssafy.aicc.evaluation.domain.ArtworkRating;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;
import com.ssafy.aicc.evaluation.rating.RatingTier;

/**
 * 작품 하나의 Rating 공개 표현(api.md 3.1). 경기 수에 따라 공개 범위가 달라진다(RTG-02, RTG-04).
 *
 * @param rating       경기 10회 미만이면 null
 * @param winRate      10회 미만이면 null. 소수점 넷째 자리까지
 * @param tier         10회 미만이면 null
 * @param measuring    10회 미만이면 true
 * @param rankEligible 20회 이상이면 true
 */
public record ArtworkRatingView(
		long artworkId,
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

	private static final int WIN_RATE_SCALE = 10_000;

	/** 저장된 Rating이 있는 작품. */
	public static ArtworkRatingView of(ArtworkRating rating) {
		long matchCount = rating.getComparisonCount();
		Integer points = RatingDisclosure.publicPoints(rating.getRatingMilli(), matchCount);
		return new ArtworkRatingView(
				rating.getArtworkId(),
				points,
				matchCount,
				rating.getWins(),
				rating.getLosses(),
				points == null ? null : winRate(rating.getWins(), matchCount),
				RatingDisclosure.measuring(matchCount),
				RatingDisclosure.rankEligible(matchCount),
				points == null ? null : RatingTier.ofPoints(points),
				rating.getAlgorithmVersion());
	}

	/**
	 * 아직 경기가 없어 `artwork_ratings` 행이 없는 작품. 점수를 초기값으로 채우지 않고 측정 중으로 둔다.
	 * 행이 없는 것과 0회인 것은 같은 상태다.
	 */
	public static ArtworkRatingView measuring(long artworkId, String algorithmVersion) {
		return new ArtworkRatingView(artworkId, null, 0L, 0L, 0L, null, true, false, null, algorithmVersion);
	}

	/** 0 방향 절단이 아니라 반올림이다. 표시용 값이고 봉인 대상이 아니다. */
	private static double winRate(long wins, long matchCount) {
		return Math.round((double) wins / matchCount * WIN_RATE_SCALE) / (double) WIN_RATE_SCALE;
	}
}
