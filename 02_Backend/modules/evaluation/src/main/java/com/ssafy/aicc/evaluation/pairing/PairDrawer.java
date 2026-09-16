package com.ssafy.aicc.evaluation.pairing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * 후보에서 Pair를 뽑는 순수 추첨기. Redis와 DB를 모른다.
 *
 * <p>절차(설계 문서 play-session.md 4.2): 필터 → 템플릿 구간 결정 → 가중 첫 작품 → 구간 내 상대 →
 * 골드 스탠다드 판정 → 좌우 무작위. 가중은 {@code 1 / (matchCount + offset)}이다(VOT-04, RTG-09).
 *
 * <p>{@link Random}을 주입받으므로 테스트는 시드를 고정한다. 추첨은 봉인 검증 대상이 아니라 부동소수점 가중을 써도 된다.
 */
public final class PairDrawer {

	private final PairDrawPolicy policy;
	private final Random random;

	public PairDrawer(PairDrawPolicy policy, Random random) {
		if (policy == null || random == null) {
			throw new IllegalArgumentException("policy and random must not be null");
		}
		this.policy = policy;
		this.random = random;
	}

	public PairDrawPolicy policy() {
		return policy;
	}

	/**
	 * 후보를 필터한 뒤 최대 {@code count}쌍을 뽑는다. 후보가 2개 미만이 되면 그때까지의 결과를 돌려준다.
	 */
	public List<DrawnPair> draw(List<PairCandidate> candidates, DrawContext context, int count) {
		if (candidates == null || context == null) {
			throw new IllegalArgumentException("candidates and context must not be null");
		}
		if (count < 0) {
			throw new IllegalArgumentException("count must not be negative");
		}

		List<PairCandidate> pool = new ArrayList<>(eligible(candidates, context));
		Set<Long> shown = new HashSet<>(context.shownArtworkIds());
		List<DrawnPair> drawn = new ArrayList<>(count);

		for (int offset = 0; offset < count; offset++) {
			pool.removeIf(candidate -> shown.contains(candidate.artworkId()));
			if (pool.size() < 2) {
				break;
			}
			int position = context.nextPosition() + offset;
			GapBand target = BlockTemplate.bandAtPosition(context.sessionId(), position);
			Selection selection = select(pool, target);

			boolean leftIsFirst = random.nextBoolean();
			PairCandidate left = leftIsFirst ? selection.first() : selection.second();
			PairCandidate right = leftIsFirst ? selection.second() : selection.first();
			drawn.add(new DrawnPair(
					left.artworkId(),
					right.artworkId(),
					selection.gold(),
					policy.bandOf(selection.first().gapPointsTo(selection.second())),
					position
			));
			shown.add(left.artworkId());
			shown.add(right.artworkId());
		}
		return drawn;
	}

	/** 본인 작품·이미 노출된 작품을 빼고 모드 필터를 적용한 후보. */
	public List<PairCandidate> eligible(List<PairCandidate> candidates, DrawContext context) {
		List<PairCandidate> filtered = new ArrayList<>();
		for (PairCandidate candidate : candidates) {
			if (candidate.creatorId() == context.voterId()) {
				continue;
			}
			if (context.shownArtworkIds().contains(candidate.artworkId())) {
				continue;
			}
			filtered.add(candidate);
		}
		return switch (context.mode()) {
			case RECOMMENDED -> filtered;
			case RECENT -> recent(filtered, context.now());
			case TOP -> top(filtered);
		};
	}

	private List<PairCandidate> recent(List<PairCandidate> candidates, Instant now) {
		Instant threshold = now.minus(policy.recentWindow());
		List<PairCandidate> result = new ArrayList<>();
		for (PairCandidate candidate : candidates) {
			if (!candidate.createdAt().isBefore(threshold)) {
				result.add(candidate);
			}
		}
		return result;
	}

	private List<PairCandidate> top(List<PairCandidate> candidates) {
		if (candidates.size() <= policy.minCandidates()) {
			return candidates;
		}
		List<PairCandidate> sorted = new ArrayList<>(candidates);
		sorted.sort(Comparator.comparingLong(PairCandidate::ratingMilli).reversed()
				.thenComparingLong(PairCandidate::artworkId));
		int keep = (int) Math.ceil(sorted.size() * policy.topFraction());
		keep = Math.max(keep, policy.minCandidates());
		return new ArrayList<>(sorted.subList(0, Math.min(keep, sorted.size())));
	}

	private Selection select(List<PairCandidate> pool, GapBand target) {
		if (target == GapBand.FAR) {
			Selection gold = selectGoldStandard(pool);
			if (gold != null) {
				return gold;
			}
		}
		PairCandidate first = pickWeighted(pool);
		for (GapBand band : widening(target)) {
			List<PairCandidate> partners = partnersIn(pool, first, band);
			if (!partners.isEmpty()) {
				return new Selection(first, pickWeighted(partners), false);
			}
		}
		List<PairCandidate> others = new ArrayList<>(pool);
		others.remove(first);
		return new Selection(first, pickWeighted(others), false);
	}

	/**
	 * 양측 경기 수가 {@code goldMinMatches} 이상이고 격차가 FAR인 조합을 찾는다.
	 * 첫 작품은 그런 상대가 하나 이상 있는 후보 중에서 가중 추첨한다.
	 */
	private Selection selectGoldStandard(List<PairCandidate> pool) {
		List<PairCandidate> established = new ArrayList<>();
		for (PairCandidate candidate : pool) {
			if (candidate.matchCount() >= policy.goldMinMatches()) {
				established.add(candidate);
			}
		}
		if (established.size() < 2) {
			return null;
		}
		List<PairCandidate> firsts = new ArrayList<>();
		for (PairCandidate candidate : established) {
			if (!partnersIn(established, candidate, GapBand.FAR).isEmpty()) {
				firsts.add(candidate);
			}
		}
		if (firsts.isEmpty()) {
			return null;
		}
		PairCandidate first = pickWeighted(firsts);
		PairCandidate second = pickWeighted(partnersIn(established, first, GapBand.FAR));
		return new Selection(first, second, true);
	}

	private List<PairCandidate> partnersIn(List<PairCandidate> pool, PairCandidate first, GapBand band) {
		List<PairCandidate> partners = new ArrayList<>();
		for (PairCandidate candidate : pool) {
			if (candidate.artworkId() == first.artworkId()) {
				continue;
			}
			if (policy.bandOf(first.gapPointsTo(candidate)) == band) {
				partners.add(candidate);
			}
		}
		return partners;
	}

	/** 목표 구간이 비었을 때 넓히는 순서. 목표부터 가까운 구간으로. */
	static List<GapBand> widening(GapBand target) {
		return switch (target) {
			case NEAR -> List.of(GapBand.NEAR, GapBand.MID, GapBand.FAR);
			case MID -> List.of(GapBand.MID, GapBand.NEAR, GapBand.FAR);
			case FAR -> List.of(GapBand.FAR, GapBand.MID, GapBand.NEAR);
		};
	}

	private PairCandidate pickWeighted(List<PairCandidate> pool) {
		if (pool.isEmpty()) {
			throw new IllegalStateException("cannot pick from an empty pool");
		}
		double total = 0d;
		double[] cumulative = new double[pool.size()];
		for (int index = 0; index < pool.size(); index++) {
			total += weight(pool.get(index));
			cumulative[index] = total;
		}
		double roll = random.nextDouble() * total;
		for (int index = 0; index < pool.size(); index++) {
			if (roll < cumulative[index]) {
				return pool.get(index);
			}
		}
		return pool.get(pool.size() - 1);
	}

	double weight(PairCandidate candidate) {
		return 1.0d / (candidate.matchCount() + policy.weightOffset());
	}

	private record Selection(PairCandidate first, PairCandidate second, boolean gold) {
	}
}
