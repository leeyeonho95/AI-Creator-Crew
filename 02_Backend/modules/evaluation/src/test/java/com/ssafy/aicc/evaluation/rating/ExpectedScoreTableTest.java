package com.ssafy.aicc.evaluation.rating;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ExpectedScoreTableTest {

	private final ExpectedScoreTable table = ExpectedScoreTable.load(
			ExpectedScoreTable.V1_RESOURCE, EloParameters.V1.maxDiffPoints());

	@Test
	void hasOneEntryPerPointAcrossPlusMinusEightHundred() {
		assertThat(table.size()).isEqualTo(1_601);
		assertThat(table.maxDiffPoints()).isEqualTo(800);
	}

	@Test
	void matchesCommittedHash() {
		assertThat(table.sha256()).isEqualTo(EloParameters.V1.expectedScoreTableSha256());
		assertThat(table.canonicalSerialization()).startsWith("-800,").endsWith("\n");
	}

	@Test
	void knownValues() {
		assertThat(table.expectedPpm(0)).isEqualTo(500_000L);
		// 600점 열세 → 3.0653%, 600점 우세 → 96.9347% (기술 스펙 4-2 실측 예시의 근거)
		assertThat(table.expectedPpm(600)).isEqualTo(30_653L);
		assertThat(table.expectedPpm(-600)).isEqualTo(969_347L);
		// 400점 = 91:9 (기술 스펙 3-7)
		assertThat(table.expectedPpm(400)).isBetween(90_000L, 91_000L);
		assertThat(table.expectedPpm(-400)).isBetween(909_000L, 910_000L);
	}

	@Test
	void isMonotonicallyNonIncreasing() {
		long previous = Long.MAX_VALUE;
		for (int diff = -800; diff <= 800; diff++) {
			long current = table.expectedPpm(diff);
			assertThat(current).as("diff %d", diff).isLessThanOrEqualTo(previous);
			previous = current;
		}
	}

	@Test
	void isSymmetricWithinRounding() {
		for (int diff = 0; diff <= 800; diff++) {
			long sum = table.expectedPpm(diff) + table.expectedPpm(-diff);
			assertThat(sum).as("diff %d", diff).isBetween(999_999L, 1_000_001L);
		}
	}

	@Test
	void saturatesOutsideRange() {
		assertThat(table.expectedPpm(5_000)).isEqualTo(table.expectedPpm(800));
		assertThat(table.expectedPpm(-5_000)).isEqualTo(table.expectedPpm(-800));
	}

	@Test
	void rejectsWrongSizeOrOutOfRangeValues() {
		assertThatThrownBy(() -> ExpectedScoreTable.of(new long[10], 800))
				.isInstanceOf(IllegalArgumentException.class);
		long[] values = new long[1_601];
		values[0] = 1_000_001L;
		assertThatThrownBy(() -> ExpectedScoreTable.of(values, 800))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void failsClearlyWhenResourceIsMissing() {
		assertThatThrownBy(() -> ExpectedScoreTable.load("rating/does-not-exist.csv", 800))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("not found");
	}
}
