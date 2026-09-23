package com.ssafy.aicc.evaluation.rating;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.ssafy.aicc.evaluation.rating.fixture.GoldenFixture;

/**
 * 커밋된 경기 1,000건을 순서대로 재계산해 기대값 파일과 정확히 같은지 본다.
 * 이 테스트가 깨지면 봉인된 시즌의 브라우저 재검증도 깨진다는 뜻이므로 값을 맞추기 위해 기대값을 고치면 안 된다.
 */
class RatingGoldenFixtureTest {

	@Test
	void replayReproducesCommittedExpectedRatingsExactly() {
		IntegerEloCalculator calculator = IntegerEloCalculator.v1();
		List<GoldenFixture.Match> matches = GoldenFixture.loadMatches();
		Map<Long, GoldenFixture.Expected> expected = GoldenFixture.loadExpected();

		assertThat(matches).hasSize(1_000);
		for (int index = 1; index < matches.size(); index++) {
			assertThat(matches.get(index).seq()).isGreaterThan(matches.get(index - 1).seq());
		}

		Map<Long, RatingState> states = new HashMap<>();
		Map<Long, long[]> winsLosses = new HashMap<>();
		for (GoldenFixture.Match match : matches) {
			RatingState winner = states.getOrDefault(match.winnerId(), initial(calculator));
			RatingState loser = states.getOrDefault(match.loserId(), initial(calculator));
			MatchOutcome outcome = calculator.apply(winner, loser);
			states.put(match.winnerId(), outcome.winner().after());
			states.put(match.loserId(), outcome.loser().after());
			winsLosses.computeIfAbsent(match.winnerId(), id -> new long[2])[0]++;
			winsLosses.computeIfAbsent(match.loserId(), id -> new long[2])[1]++;
		}

		assertThat(states.keySet()).containsExactlyInAnyOrderElementsOf(expected.keySet());
		expected.forEach((workId, want) -> {
			RatingState got = states.get(workId);
			long[] wl = winsLosses.get(workId);
			assertThat(got.ratingMilli()).as("work %d rating", workId).isEqualTo(want.ratingMilli());
			assertThat(got.matchCount()).as("work %d matches", workId).isEqualTo(want.matchCount());
			assertThat(wl[0]).as("work %d wins", workId).isEqualTo(want.wins());
			assertThat(wl[1]).as("work %d losses", workId).isEqualTo(want.losses());
			assertThat(want.wins() + want.losses()).isEqualTo(want.matchCount());
		});
	}

	@Test
	void replayIsDeterministicAcrossRuns() {
		IntegerEloCalculator first = IntegerEloCalculator.v1();
		IntegerEloCalculator second = IntegerEloCalculator.v1();
		List<GoldenFixture.Match> matches = GoldenFixture.loadMatches();

		assertThat(finalRatings(first, matches)).isEqualTo(finalRatings(second, matches));
	}

	private static RatingState initial(RatingCalculator calculator) {
		return new RatingState(calculator.initialRatingMilli(), 0);
	}

	private static Map<Long, Long> finalRatings(RatingCalculator calculator, List<GoldenFixture.Match> matches) {
		Map<Long, RatingState> states = new HashMap<>();
		for (GoldenFixture.Match match : matches) {
			RatingState winner = states.getOrDefault(match.winnerId(), initial(calculator));
			RatingState loser = states.getOrDefault(match.loserId(), initial(calculator));
			MatchOutcome outcome = calculator.apply(winner, loser);
			states.put(match.winnerId(), outcome.winner().after());
			states.put(match.loserId(), outcome.loser().after());
		}
		Map<Long, Long> ratings = new HashMap<>();
		states.forEach((id, state) -> ratings.put(id, state.ratingMilli()));
		return ratings;
	}
}
