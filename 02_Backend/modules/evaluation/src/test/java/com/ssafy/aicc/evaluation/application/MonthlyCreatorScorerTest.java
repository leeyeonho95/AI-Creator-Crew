package com.ssafy.aicc.evaluation.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.ssafy.aicc.evaluation.application.ArtworkCreatorLookup.ArtworkCreator;
import com.ssafy.aicc.evaluation.application.MonthlyCreatorScorer.ScoredCreator;
import com.ssafy.aicc.evaluation.application.MonthlyRatingCalculator.RankedMonthlyArtwork;

class MonthlyCreatorScorerTest {

	private static final long INITIAL = 1_000_000L;

	private final MonthlyCreatorScorer scorer = new MonthlyCreatorScorer(INITIAL);

	/** 레이팅 내림차순으로 준다 — scorer 가 그 순서를 전제한다. */
	private static List<RankedMonthlyArtwork> ranked(long... ratingsDescending) {
		return java.util.stream.IntStream.range(0, ratingsDescending.length)
				.mapToObj(i -> new RankedMonthlyArtwork(i + 1L, ratingsDescending[i], 20L))
				.toList();
	}

	private static Map<Long, ArtworkCreator> allOwnedBy(long creatorId, int works) {
		Map<Long, ArtworkCreator> map = new HashMap<>();
		for (long id = 1; id <= works; id++) {
			map.put(id, new ArtworkCreator(id, creatorId, "작가" + creatorId, false, null, true));
		}
		return map;
	}

	/**
	 * 가상용님이 든 예시 그대로. 한 작품 1300인 사람이 세 작품 1150인 사람에게 진다.
	 *
	 * <pre>
	 * 한 작품 1300  ->  (1300 + 1000 + 1000) / 3 = 1100
	 * 세 작품 1150  ->  (1150 + 1150 + 1150) / 3 = 1150
	 * </pre>
	 */
	@Test
	void steadyCreatorBeatsOneHitWonder() {
		List<RankedMonthlyArtwork> rows = List.of(
				new RankedMonthlyArtwork(1L, 1_300_000L, 20L),  // A 의 유일한 작품
				new RankedMonthlyArtwork(2L, 1_150_000L, 20L),  // B
				new RankedMonthlyArtwork(3L, 1_150_000L, 20L),
				new RankedMonthlyArtwork(4L, 1_150_000L, 20L));
		Map<Long, ArtworkCreator> creators = Map.of(
				1L, new ArtworkCreator(1L, 10L, "A", false, null, true),
				2L, new ArtworkCreator(2L, 20L, "B", false, null, true),
				3L, new ArtworkCreator(3L, 20L, "B", false, null, true),
				4L, new ArtworkCreator(4L, 20L, "B", false, null, true));

		List<ScoredCreator> scored = scorer.score(rows, creators, Map.of());

		assertThat(scored).extracting(ScoredCreator::creatorId).containsExactly(20L, 10L);
		assertThat(scored.get(0).scoreMilli()).isEqualTo(1_150_000L);
		assertThat(scored.get(1).scoreMilli()).isEqualTo(1_100_000L);
	}

	/** 작품을 많이 낸다고 점수가 오르지 않는다. 상위 3작만 본다. */
	@Test
	void moreWorksDoNotRaiseTheScore() {
		List<ScoredCreator> three = scorer.score(
				ranked(1_200_000L, 1_200_000L, 1_200_000L), allOwnedBy(10L, 3), Map.of());
		List<ScoredCreator> six = scorer.score(
				ranked(1_200_000L, 1_200_000L, 1_200_000L, 900_000L, 900_000L, 900_000L),
				allOwnedBy(10L, 6), Map.of());

		assertThat(six.get(0).scoreMilli()).isEqualTo(three.get(0).scoreMilli());
		assertThat(six.get(0).works()).isEqualTo(6);
	}

	@Test
	void qualifiesWithASingleEligibleWork() {
		List<ScoredCreator> scored = scorer.score(ranked(1_300_000L), allOwnedBy(10L, 1), Map.of());

		assertThat(scored).hasSize(1);
		assertThat(scored.get(0).works()).isEqualTo(1);
		assertThat(scored.get(0).scoreMilli()).isEqualTo((1_300_000L + INITIAL + INITIAL) / 3);
	}

	@Test
	void sumsVotesAndMatchesAcrossWorks() {
		Map<Long, Long> votes = Map.of(1L, 30L, 2L, 20L);
		List<ScoredCreator> scored = scorer.score(
				List.of(new RankedMonthlyArtwork(1L, 1_200_000L, 40L),
						new RankedMonthlyArtwork(2L, 1_100_000L, 25L)),
				allOwnedBy(10L, 2), votes);

		assertThat(scored.get(0).votes()).isEqualTo(50L);
		assertThat(scored.get(0).matches()).isEqualTo(65L);
	}

	/** 숨긴 작품은 점수에 들어가지만 대표 작품으로는 안 나간다. */
	@Test
	void picksTopDisplayableWorkOnly() {
		List<RankedMonthlyArtwork> rows = ranked(1_300_000L, 1_200_000L);
		Map<Long, ArtworkCreator> creators = Map.of(
				1L, new ArtworkCreator(1L, 10L, "A", false, null, false),  // 1위인데 숨김
				2L, new ArtworkCreator(2L, 10L, "A", false, null, true));

		List<ScoredCreator> scored = scorer.score(rows, creators, Map.of());

		assertThat(scored.get(0).scoreMilli())
				.as("숨긴 작품도 점수에는 들어간다")
				.isEqualTo((1_300_000L + 1_200_000L + INITIAL) / 3);
		assertThat(scored.get(0).topDisplayableArtworkId()).isEqualTo(2L);
	}

	@Test
	void leavesTopWorkNullWhenEverythingIsHidden() {
		Map<Long, ArtworkCreator> hidden = Map.of(
				1L, new ArtworkCreator(1L, 10L, "A", false, null, false));

		List<ScoredCreator> scored = scorer.score(ranked(1_300_000L), hidden, Map.of());

		assertThat(scored.get(0).topDisplayableArtworkId()).isNull();
	}

	/** 점수가 같으면 창작자 id 오름차순. 커서가 위치를 유일하게 정하려면 2단이 필요하다. */
	@Test
	void breaksScoreTiesByCreatorId() {
		List<RankedMonthlyArtwork> rows = ranked(1_200_000L, 1_200_000L);
		Map<Long, ArtworkCreator> creators = Map.of(
				1L, new ArtworkCreator(1L, 77L, "늦은번호", false, null, true),
				2L, new ArtworkCreator(2L, 33L, "빠른번호", false, null, true));

		List<ScoredCreator> scored = scorer.score(rows, creators, Map.of());

		assertThat(scored).extracting(ScoredCreator::creatorId).containsExactly(33L, 77L);
	}

	/** 지워진 작품은 점수에 넣을 근거가 없다. */
	@Test
	void skipsArtworksWithoutACreator() {
		List<ScoredCreator> scored = scorer.score(ranked(1_300_000L, 1_200_000L), Map.of(
				2L, new ArtworkCreator(2L, 10L, "A", false, null, true)), Map.of());

		assertThat(scored).hasSize(1);
		assertThat(scored.get(0).works()).isEqualTo(1);
	}
}
