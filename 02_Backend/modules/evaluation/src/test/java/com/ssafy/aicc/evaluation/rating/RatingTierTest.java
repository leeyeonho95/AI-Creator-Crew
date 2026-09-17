package com.ssafy.aicc.evaluation.rating;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RatingTierTest {

	@ParameterizedTest
	@CsvSource({
			"0, BRONZE",
			"999, BRONZE",
			"1000, SILVER",
			"1199, SILVER",
			"1200, GOLD",
			"1399, GOLD",
			"1400, PLATINUM",
			"1599, PLATINUM",
			"1600, DIAMOND",
			"1842, DIAMOND"
	})
	void mapsPointsToTierByFloor(long points, RatingTier expected) {
		assertThat(RatingTier.ofPoints(points)).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource({
			"999999, BRONZE",
			"1000000, SILVER",
			"1199999, SILVER",
			"1200000, GOLD",
			"1471000, PLATINUM",
			"1842375, DIAMOND"
	})
	void truncatesMilliBeforeMapping(long ratingMilli, RatingTier expected) {
		assertThat(RatingTier.ofMilli(ratingMilli)).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource({"SILVER, 1000", "GOLD, 1200", "PLATINUM, 1400", "DIAMOND, 1600"})
	void exposesFloors(RatingTier tier, long floor) {
		assertThat(tier.floorPoints()).isEqualTo(floor);
	}
}
