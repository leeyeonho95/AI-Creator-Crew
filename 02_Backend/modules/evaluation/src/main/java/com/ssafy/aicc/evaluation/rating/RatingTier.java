package com.ssafy.aicc.evaluation.rating;

/**
 * 스타일별 5단 티어. 경계는 1000 / 1200 / 1400 / 1600 점수(RTG-06, 기술 스펙 4-1).
 * 초기 Rating 1000은 SILVER 시작점에 놓인다.
 */
public enum RatingTier {

	BRONZE(Long.MIN_VALUE),
	SILVER(1000L),
	GOLD(1200L),
	PLATINUM(1400L),
	DIAMOND(1600L);

	private static final long MILLI_PER_POINT = 1_000L;

	private final long floorPoints;

	RatingTier(long floorPoints) {
		this.floorPoints = floorPoints;
	}

	/** 티어 하한 점수. BRONZE는 하한이 없다. */
	public long floorPoints() {
		return floorPoints;
	}

	/** 1/1000 단위 Rating의 티어. 점수 변환은 0 방향 절단이다. */
	public static RatingTier ofMilli(long ratingMilli) {
		if (ratingMilli < 0) {
			throw new IllegalArgumentException("ratingMilli must not be negative");
		}
		return ofPoints(ratingMilli / MILLI_PER_POINT);
	}

	/** 점수 단위 Rating의 티어. */
	public static RatingTier ofPoints(long points) {
		RatingTier[] tiers = values();
		for (int index = tiers.length - 1; index >= 0; index--) {
			if (points >= tiers[index].floorPoints) {
				return tiers[index];
			}
		}
		return BRONZE;
	}
}
