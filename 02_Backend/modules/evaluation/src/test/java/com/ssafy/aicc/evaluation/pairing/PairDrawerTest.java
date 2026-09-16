package com.ssafy.aicc.evaluation.pairing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Test;

class PairDrawerTest {

	private static final Instant NOW = Instant.parse("2026-09-15T00:00:00Z");
	private static final long VOTER = 99L;

	private final PairDrawPolicy policy = PairDrawPolicy.DEFAULT;

	@Test
	void excludesVoterOwnWorksAndAlreadyShownWorks() {
		List<PairCandidate> candidates = new ArrayList<>();
		candidates.add(candidate(1, VOTER, 1000, 5));
		candidates.add(candidate(2, VOTER, 1000, 5));
		candidates.add(candidate(3, 7, 1000, 5));
		candidates.add(candidate(4, 7, 1010, 5));
		candidates.add(candidate(5, 8, 1020, 5));
		DrawContext context = context("s", Set.of(5L), 0);

		List<DrawnPair> pairs = new PairDrawer(policy, new Random(1)).draw(candidates, context, 3);

		assertThat(pairs).hasSize(1);
		assertThat(pairs.get(0).contains(1)).isFalse();
		assertThat(pairs.get(0).contains(2)).isFalse();
		assertThat(pairs.get(0).contains(5)).isFalse();
		assertThat(Set.of(pairs.get(0).leftArtworkId(), pairs.get(0).rightArtworkId())).containsExactlyInAnyOrder(3L, 4L);
	}

	@Test
	void neverShowsTheSameWorkTwiceWithinOneDraw() {
		List<PairCandidate> candidates = spread(40);

		List<DrawnPair> pairs = new PairDrawer(policy, new Random(7)).draw(candidates, context("s", Set.of(), 0), 20);

		assertThat(pairs).hasSize(20);
		Set<Long> seen = new HashSet<>();
		for (DrawnPair pair : pairs) {
			assertThat(seen.add(pair.leftArtworkId())).as("left %d reused", pair.leftArtworkId()).isTrue();
			assertThat(seen.add(pair.rightArtworkId())).as("right %d reused", pair.rightArtworkId()).isTrue();
		}
	}

	@Test
	void returnsEmptyWhenFewerThanTwoCandidatesRemain() {
		List<PairCandidate> candidates = List.of(candidate(1, 1, 1000, 0), candidate(2, 2, 1000, 0));

		List<DrawnPair> pairs = new PairDrawer(policy, new Random(3)).draw(candidates, context("s", Set.of(2L), 0), 3);

		assertThat(pairs).isEmpty();
	}

	@Test
	void isReproducibleForTheSameSeed() {
		List<PairCandidate> candidates = spread(60);
		DrawContext context = context("session-x", Set.of(), 0);

		List<DrawnPair> first = new PairDrawer(policy, new Random(42)).draw(candidates, context, 10);
		List<DrawnPair> second = new PairDrawer(policy, new Random(42)).draw(candidates, context, 10);

		assertThat(first).isEqualTo(second);
	}

	@Test
	void assignsPositionsFromContextAndRandomizesSides() {
		List<PairCandidate> candidates = spread(60);
		DrawContext context = context("session-y", Set.of(), 7);

		List<DrawnPair> pairs = new PairDrawer(policy, new Random(5)).draw(candidates, context, 5);

		assertThat(pairs).extracting(DrawnPair::position).containsExactly(7, 8, 9, 10, 11);

		// 좌우 무작위: 후보 두 개만 있을 때 여러 세션에서 양쪽 배치가 모두 나타난다
		List<PairCandidate> two = List.of(candidate(1, 1, 1000, 0), candidate(2, 2, 1000, 0));
		Set<Long> lefts = new HashSet<>();
		Random random = new Random(11);
		for (int run = 0; run < 50; run++) {
			lefts.add(new PairDrawer(policy, random).draw(two, context("s" + run, Set.of(), 0), 1).get(0).leftArtworkId());
		}
		assertThat(lefts).containsExactlyInAnyOrder(1L, 2L);
	}

	@Test
	void followsSevenTwoOneGapDistributionWhenCandidatesAreAbundant() {
		List<PairCandidate> candidates = spread(1_000);
		PairDrawer drawer = new PairDrawer(policy, new Random(2026));
		Map<GapBand, Integer> counts = new EnumMap<>(GapBand.class);
		int total = 0;
		for (int session = 0; session < 300; session++) {
			for (DrawnPair pair : drawer.draw(candidates, context("dist-" + session, Set.of(), 0), 10)) {
				counts.merge(pair.band(), 1, Integer::sum);
				total++;
			}
		}

		assertThat(total).isEqualTo(3_000);
		assertThat(ratio(counts, GapBand.NEAR, total)).isBetween(0.60d, 0.80d);
		assertThat(ratio(counts, GapBand.MID, total)).isBetween(0.10d, 0.30d);
		assertThat(ratio(counts, GapBand.FAR, total)).isBetween(0.05d, 0.15d);
	}

	@Test
	void placesGoldStandardOnlyAtTheFarSlotWhenBothSidesQualify() {
		// 20경기 이상이면서 400점 이상 벌어진 조합이 존재하는 후보
		List<PairCandidate> candidates = new ArrayList<>();
		for (int index = 0; index < 20; index++) {
			candidates.add(candidate(100 + index, 1, 900 + index * 5, 25));
			candidates.add(candidate(200 + index, 2, 1500 + index * 5, 30));
		}
		String sessionId = "gold-session";
		int farIndex = BlockTemplate.forBlock(sessionId, 0).farIndex();

		List<DrawnPair> pairs = new PairDrawer(policy, new Random(9)).draw(candidates, context(sessionId, Set.of(), 0), 10);

		assertThat(pairs).hasSize(10);
		for (DrawnPair pair : pairs) {
			if (pair.position() == farIndex) {
				assertThat(pair.goldStandard()).isTrue();
				assertThat(pair.band()).isEqualTo(GapBand.FAR);
			} else {
				assertThat(pair.goldStandard()).isFalse();
			}
		}
	}

	@Test
	void fallsBackToOrdinaryFarPairWhenNoCandidateHasEnoughMatches() {
		List<PairCandidate> candidates = new ArrayList<>();
		for (int index = 0; index < 20; index++) {
			candidates.add(candidate(100 + index, 1, 900 + index * 5, 3));
			candidates.add(candidate(200 + index, 2, 1500 + index * 5, 4));
		}
		String sessionId = "no-gold";
		int farIndex = BlockTemplate.forBlock(sessionId, 0).farIndex();

		List<DrawnPair> pairs = new PairDrawer(policy, new Random(13)).draw(candidates, context(sessionId, Set.of(), 0), 10);

		DrawnPair farPair = pairs.stream().filter(pair -> pair.position() == farIndex).findFirst().orElseThrow();
		assertThat(farPair.goldStandard()).isFalse();
		assertThat(farPair.band()).isEqualTo(GapBand.FAR);
	}

	@Test
	void widensToNeighbouringBandsWhenTargetBandIsEmpty() {
		// 모두 1000점 근처라 MID·FAR 상대가 없다. 템플릿이 무엇이든 NEAR 쌍이 나와야 한다.
		List<PairCandidate> candidates = new ArrayList<>();
		for (int index = 0; index < 30; index++) {
			candidates.add(candidate(index + 1, index % 5 + 1, 1000 + index, 0));
		}

		List<DrawnPair> pairs = new PairDrawer(policy, new Random(21)).draw(candidates, context("narrow", Set.of(), 0), 10);

		assertThat(pairs).hasSize(10);
		assertThat(pairs).allMatch(pair -> pair.band() == GapBand.NEAR);
		assertThat(pairs).noneMatch(DrawnPair::goldStandard);
	}

	@Test
	void recentModeKeepsOnlyWorksInsideTheWindow() {
		List<PairCandidate> candidates = List.of(
				new PairCandidate(1, 1, 1_000_000, 0, NOW.minus(Duration.ofDays(31))),
				new PairCandidate(2, 2, 1_000_000, 0, NOW.minus(Duration.ofDays(30))),
				new PairCandidate(3, 3, 1_000_000, 0, NOW.minus(Duration.ofDays(1)))
		);
		DrawContext context = new DrawContext("s", VOTER, PlayMode.RECENT, Set.of(), 0, NOW);

		List<PairCandidate> eligible = new PairDrawer(policy, new Random(1)).eligible(candidates, context);

		assertThat(eligible).extracting(PairCandidate::artworkId).containsExactly(2L, 3L);
	}

	@Test
	void topModeKeepsUpperFractionButNeverFewerThanMinimum() {
		List<PairCandidate> candidates = spread(100);
		DrawContext context = new DrawContext("s", VOTER, PlayMode.TOP, Set.of(), 0, NOW);

		List<PairCandidate> eligible = new PairDrawer(policy, new Random(1)).eligible(candidates, context);

		assertThat(eligible).hasSize(30);
		long minRating = eligible.stream().mapToLong(PairCandidate::ratingMilli).min().orElseThrow();
		long excludedMax = candidates.stream()
				.filter(candidate -> !eligible.contains(candidate))
				.mapToLong(PairCandidate::ratingMilli).max().orElseThrow();
		assertThat(minRating).isGreaterThanOrEqualTo(excludedMax);

		List<PairCandidate> few = spread(10);
		assertThat(new PairDrawer(policy, new Random(1)).eligible(few, context)).hasSize(8);
	}

	@Test
	void weightsNewWorksMoreHeavily() {
		PairDrawer drawer = new PairDrawer(policy, new Random(1));

		assertThat(drawer.weight(candidate(1, 1, 1000, 0))).isEqualTo(1.0d / 10);
		assertThat(drawer.weight(candidate(1, 1, 1000, 90))).isEqualTo(1.0d / 100);
	}

	private static double ratio(Map<GapBand, Integer> counts, GapBand band, int total) {
		return counts.getOrDefault(band, 0) / (double) total;
	}

	private static DrawContext context(String sessionId, Set<Long> shown, int nextPosition) {
		return new DrawContext(sessionId, VOTER, PlayMode.RECOMMENDED, shown, nextPosition, NOW);
	}

	private static PairCandidate candidate(long id, long creatorId, long ratingPoints, long matchCount) {
		return new PairCandidate(id, creatorId, ratingPoints * 1_000L, matchCount, NOW.minus(Duration.ofDays(3)));
	}

	/** Rating 800~1800점, 경기 수 0~59가 고르게 섞인 후보. 창작자는 8명 순환. */
	private static List<PairCandidate> spread(int count) {
		List<PairCandidate> candidates = new ArrayList<>(count);
		for (int index = 0; index < count; index++) {
			long rating = 800 + (index * 997L) % 1_001;
			candidates.add(candidate(index + 1, index % 8 + 1, rating, (index * 7L) % 60));
		}
		return candidates;
	}
}
