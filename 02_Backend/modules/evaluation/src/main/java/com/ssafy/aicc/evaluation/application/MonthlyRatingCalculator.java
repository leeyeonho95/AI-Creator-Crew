package com.ssafy.aicc.evaluation.application;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.ssafy.aicc.evaluation.rating.IntegerEloCalculator;
import com.ssafy.aicc.evaluation.rating.MatchOutcome;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;
import com.ssafy.aicc.evaluation.rating.RatingState;

/**
 * 그 달 경기만으로 레이팅을 처음부터 다시 계산한다.
 *
 * <p><b>누적 레이팅과 계산기가 같다.</b> {@link IntegerEloCalculator} 를 그대로 쓰고 입력만 다르다 —
 * 평생 경기 전부를 넣으면 누적, 그 달 경기만 넣으면 월별이다. 규칙을 두 벌 두면 화면과 체인이 갈린다.
 *
 * <p>달라지는 것은 시작 상태뿐이다. 전원이 {@code (초기 레이팅, 0경기)} 에서 출발하므로
 *
 * <ul>
 *   <li>레이팅이 1000 부터 다시 쌓인다
 *   <li><b>K 계수가 그 달 안에서 세진다.</b> {@link RatingState#matchCount()} 가 K 를 고르는 값인데
 *       여기서 0 부터 올라가므로 누적 경기 수는 개입하지 않는다. 따로 처리할 것이 없다
 * </ul>
 *
 * <p><b>체인이 봉인한 값과 같은 규칙이다.</b> {@code 03_Chain/verify} 의 {@code recompute()} 가 같은
 * 순서로 같은 계산을 하고, 그 결과가 {@code rankingHash} 로 봉인돼 있다. 정렬 기준이나 임계값을
 * 여기서 바꾸면 이미 봉인된 시즌과 어긋난다 — 사실상 바꿀 수 없는 값이다.
 */
public final class MonthlyRatingCalculator {

	private final IntegerEloCalculator calculator;

	public MonthlyRatingCalculator(IntegerEloCalculator calculator) {
		if (calculator == null) {
			throw new IllegalArgumentException("calculator must not be null");
		}
		this.calculator = calculator;
	}

	public static MonthlyRatingCalculator v1() {
		return new MonthlyRatingCalculator(IntegerEloCalculator.v1());
	}

	/**
	 * 모두가 출발하는 레이팅. 창작자 점수에서 모자란 자리를 채울 때도 이 값을 쓴다
	 * ({@link MonthlyCreatorScorer}).
	 */
	public long initialRatingMilli() {
		return calculator.initialRatingMilli();
	}

	/**
	 * 경기를 받은 순서대로 적용해 작품별 최종 상태를 낸다.
	 *
	 * <p><b>순서가 결과를 바꾼다.</b> Elo 는 비가환이라 같은 경기라도 순서가 다르면 값이 달라진다.
	 * 호출하는 쪽이 {@code voted_at ASC, id ASC} 로 읽어와야 한다.
	 *
	 * @return 작품 id → 그 달 최종 상태. 경기에 한 번이라도 나온 작품이 전부 들어 있다
	 */
	public Map<Long, RatingState> replay(List<MonthlyMatch> matches) {
		if (matches == null) {
			throw new IllegalArgumentException("matches must not be null");
		}

		long initialMilli = calculator.initialRatingMilli();
		RatingState initial = new RatingState(initialMilli, 0L);
		Map<Long, RatingState> states = new HashMap<>();

		for (MonthlyMatch match : matches) {
			long winnerId = match.selectedArtworkId();
			long loserId = match.loserArtworkId();

			MatchOutcome outcome = calculator.apply(
					states.getOrDefault(winnerId, initial),
					states.getOrDefault(loserId, initial));

			states.put(winnerId, outcome.winner().after());
			states.put(loserId, outcome.loser().after());
		}
		return states;
	}

	/**
	 * 그 달 순위. 경기 20회 이상만 남기고 레이팅 내림차순, 같으면 작품 id 오름차순이다.
	 *
	 * <p><b>정렬은 milli 원값으로 한다.</b> 공개 응답의 정수 점수({@code ratingMilli / 1000})로 가르면
	 * 1,211,411 과 1,211,004 가 둘 다 1211 이 되어 동점이 되고, 그러면 작품 id 로 갈려서 체인이
	 * 봉인한 순서와 달라진다.
	 *
	 * <p>2단째까지 가는 이유는 동점이 실제로 생기기 때문이다. 정렬 키가 유일하지 않으면 커서
	 * 페이지네이션에서 행이 누락되거나 중복된다.
	 */
	public List<RankedMonthlyArtwork> rank(Map<Long, RatingState> states) {
		if (states == null) {
			throw new IllegalArgumentException("states must not be null");
		}

		List<RankedMonthlyArtwork> ranked = new ArrayList<>();
		for (Map.Entry<Long, RatingState> entry : states.entrySet()) {
			RatingState state = entry.getValue();
			if (!RatingDisclosure.rankEligible(state.matchCount())) {
				continue;
			}
			ranked.add(new RankedMonthlyArtwork(entry.getKey(), state.ratingMilli(), state.matchCount()));
		}

		ranked.sort(Comparator
				.comparingLong(RankedMonthlyArtwork::ratingMilli).reversed()
				.thenComparingLong(RankedMonthlyArtwork::artworkId));
		return ranked;
	}

	/** {@link #replay}와 {@link #rank}를 이어서 부르는 짧은 길. */
	public List<RankedMonthlyArtwork> rankOf(List<MonthlyMatch> matches) {
		return rank(replay(matches));
	}

	/**
	 * 작품별 그 달 표 수 — 선택된 횟수다.
	 *
	 * <p><b>순위에는 쓰지 않는다.</b> 화면에 「25표 / 30전」으로 같이 보여주기 위한 보조 지표다.
	 * 2026-09-18 이전에는 이 값이 정렬 기준이었는데, 표 수는 `승률 × 경기 수`라 많이 나온 작품이
	 * 유리해서 Elo로 바꿨다. 9001 시즌에서 승률 89%(28경기)가 표 수 10위였다.
	 *
	 * <p>체인 쪽 {@code lib/badges.js}의 {@code voteCounts}와 같은 값이다. 거기서도 순위와 분리해
	 * 두고 있다.
	 */
	public static Map<Long, Long> countVotes(List<MonthlyMatch> matches) {
		if (matches == null) {
			throw new IllegalArgumentException("matches must not be null");
		}
		Map<Long, Long> votes = new HashMap<>();
		for (MonthlyMatch match : matches) {
			votes.merge(match.selectedArtworkId(), 1L, Long::sum);
			votes.putIfAbsent(match.loserArtworkId(), 0L);
		}
		return votes;
	}

	/**
	 * 그 달 순위 한 줄.
	 *
	 * @param ratingMilli 정렬에 쓰는 원값. 화면에 내보낼 때만 1000 으로 나눈다
	 * @param matchCount  그 달 경기 수. 20 이상만 여기 들어온다
	 */
	public record RankedMonthlyArtwork(long artworkId, long ratingMilli, long matchCount) {
	}
}
