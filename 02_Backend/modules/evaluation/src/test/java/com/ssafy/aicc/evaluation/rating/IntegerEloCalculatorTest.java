package com.ssafy.aicc.evaluation.rating;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class IntegerEloCalculatorTest {

	private static final long INITIAL = 1_000_000L;

	private final IntegerEloCalculator calculator = IntegerEloCalculator.v1();

	@Test
	void matchesChainSpecWorkedExample() {
		// 기술 스펙 4-2 실측: 신규작(1000, 0경기)이 강자(1600, 200경기)를 이기면 +31.019 / −15.509
		MatchOutcome outcome = calculator.apply(
				new RatingState(1_000_000L, 0),
				new RatingState(1_600_000L, 200));

		assertThat(outcome.winner().ratingDeltaMilli()).isEqualTo(31_019L);
		assertThat(outcome.winner().ratingAfterMilli()).isEqualTo(1_031_019L);
		assertThat(outcome.winner().kFactorMilli()).isEqualTo(32_000L);
		assertThat(outcome.loser().ratingDeltaMilli()).isEqualTo(-15_509L);
		assertThat(outcome.loser().ratingAfterMilli()).isEqualTo(1_584_491L);
		assertThat(outcome.loser().kFactorMilli()).isEqualTo(16_000L);
		assertThat(outcome.algorithmVersion()).isEqualTo("elo-int-v1");
	}

	@Test
	void equalRatingsFirstWinMovesHalfOfK() {
		MatchOutcome outcome = calculator.apply(new RatingState(INITIAL, 0), new RatingState(INITIAL, 0));

		assertThat(outcome.winner().ratingDeltaMilli()).isEqualTo(16_000L);
		assertThat(outcome.loser().ratingDeltaMilli()).isEqualTo(-16_000L);
		assertThat(outcome.winner().matchCountAfter()).isEqualTo(1);
		assertThat(outcome.loser().after()).isEqualTo(new RatingState(984_000L, 1));
	}

	@Test
	void switchesToEstablishedKAtTwentyMatches() {
		MatchOutcome nineteen = calculator.apply(new RatingState(INITIAL, 19), new RatingState(INITIAL, 19));
		MatchOutcome twenty = calculator.apply(new RatingState(INITIAL, 20), new RatingState(INITIAL, 20));

		assertThat(nineteen.winner().kFactorMilli()).isEqualTo(32_000L);
		assertThat(nineteen.winner().ratingDeltaMilli()).isEqualTo(16_000L);
		assertThat(twenty.winner().kFactorMilli()).isEqualTo(16_000L);
		assertThat(twenty.winner().ratingDeltaMilli()).isEqualTo(8_000L);
	}

	@Test
	void isNotZeroSumWhenKFactorsDiffer() {
		MatchOutcome outcome = calculator.apply(new RatingState(INITIAL, 0), new RatingState(INITIAL, 50));

		assertThat(outcome.winner().ratingDeltaMilli()).isEqualTo(16_000L);
		assertThat(outcome.loser().ratingDeltaMilli()).isEqualTo(-8_000L);
	}

	@Test
	void truncatesSubPointDifferencesTowardZero() {
		// 7 milli 차이는 0점 차이로 본다. floor였다면 −1점이 되어 다른 테이블 항목을 읽는다.
		MatchOutcome higherWins = calculator.apply(new RatingState(1_000_007L, 0), new RatingState(INITIAL, 0));
		MatchOutcome lowerWins = calculator.apply(new RatingState(INITIAL, 0), new RatingState(1_000_007L, 0));

		assertThat(higherWins.winner().ratingDeltaMilli()).isEqualTo(16_000L);
		assertThat(lowerWins.winner().ratingDeltaMilli()).isEqualTo(16_000L);
		assertThat(IntegerEloCalculator.pointDiff(1_000_007L, INITIAL)).isZero();
		assertThat(IntegerEloCalculator.pointDiff(INITIAL, 1_000_007L)).isZero();
		assertThat(IntegerEloCalculator.pointDiff(1_001_000L, INITIAL)).isEqualTo(-1L);
		assertThat(IntegerEloCalculator.pointDiff(1_001_999L, INITIAL)).isEqualTo(-1L);
	}

	@Test
	void saturatesBeyondEightHundredPoints() {
		MatchOutcome atLimit = calculator.apply(new RatingState(INITIAL, 0), new RatingState(1_800_000L, 0));
		MatchOutcome beyondLimit = calculator.apply(new RatingState(INITIAL, 0), new RatingState(9_000_000L, 0));

		assertThat(beyondLimit.winner().ratingDeltaMilli()).isEqualTo(atLimit.winner().ratingDeltaMilli());
		assertThat(beyondLimit.loser().ratingDeltaMilli()).isEqualTo(atLimit.loser().ratingDeltaMilli());
	}

	@Test
	void clampsLoserAtFloorAndRecordsActualDelta() {
		// 5점짜리 패자가 0점 승자에게 지면 기대승률 약 50.7%로 −16230이 계산되지만 하한 0에서 멈춘다.
		MatchOutcome outcome = calculator.apply(new RatingState(0L, 0), new RatingState(5_000L, 0));

		assertThat(outcome.loser().ratingAfterMilli()).isZero();
		assertThat(outcome.loser().ratingDeltaMilli()).isEqualTo(-5_000L);
		assertThat(outcome.winner().ratingDeltaMilli()).isEqualTo(16_230L);
	}

	@Test
	void barelyMovesHeavyUnderdogWhoLoses() {
		// 패자가 995점 열세면 기대승률은 포화값 0.99%라 감점이 316밀리에 그친다.
		MatchOutcome outcome = calculator.apply(new RatingState(INITIAL, 0), new RatingState(5_000L, 0));

		assertThat(outcome.loser().ratingDeltaMilli()).isEqualTo(-316L);
		assertThat(outcome.winner().ratingDeltaMilli()).isEqualTo(316L);
	}

	@Test
	void exposesVersionAndInitialRating() {
		assertThat(calculator.algorithmVersion()).isEqualTo("elo-int-v1");
		assertThat(calculator.initialRatingMilli()).isEqualTo(INITIAL);
	}

	@Test
	void rejectsTableWhoseHashDoesNotMatchParameters() {
		long[] values = new long[EloParameters.V1.maxDiffPoints() * 2 + 1];
		java.util.Arrays.fill(values, 500_000L);
		ExpectedScoreTable tampered = ExpectedScoreTable.of(values, EloParameters.V1.maxDiffPoints());

		assertThatThrownBy(() -> new IntegerEloCalculator(EloParameters.V1, tampered))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("hash mismatch");
	}

	@Test
	void rejectsNegativeInputs() {
		assertThatThrownBy(() -> new RatingState(-1L, 0))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new RatingState(0L, -1))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
