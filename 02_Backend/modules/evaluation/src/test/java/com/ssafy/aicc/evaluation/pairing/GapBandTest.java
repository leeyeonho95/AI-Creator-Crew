package com.ssafy.aicc.evaluation.pairing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GapBandTest {

	@ParameterizedTest
	@CsvSource({
			"0, NEAR",
			"149, NEAR",
			"-149, NEAR",
			"150, MID",
			"399, MID",
			"-399, MID",
			"400, FAR",
			"1200, FAR"
	})
	void classifiesByAbsoluteGapWithDefaultBounds(long gapPoints, GapBand expected) {
		assertThat(GapBand.of(gapPoints, 150, 400)).isEqualTo(expected);
		assertThat(PairDrawPolicy.DEFAULT.bandOf(gapPoints)).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource({
			"1000000, 1149999, 149",
			"1000000, 1150000, 150",
			"1150000, 1000000, 150",
			"1000999, 1000000, 0"
	})
	void candidateGapTruncatesMilliTowardZero(long first, long second, long expectedGap) {
		PairCandidate a = new PairCandidate(1, 1, first, 0, Instant.EPOCH);
		PairCandidate b = new PairCandidate(2, 2, second, 0, Instant.EPOCH);

		assertThat(a.gapPointsTo(b)).isEqualTo(expectedGap);
	}

	@org.junit.jupiter.api.Test
	void policyRejectsInvertedBounds() {
		assertThatThrownBy(() -> new PairDrawPolicy(10, Duration.ofDays(30), 0.3d, 400, 150, 20L, 8))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new PairDrawPolicy(10, Duration.ofDays(30), 1.5d, 150, 400, 20L, 8))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
