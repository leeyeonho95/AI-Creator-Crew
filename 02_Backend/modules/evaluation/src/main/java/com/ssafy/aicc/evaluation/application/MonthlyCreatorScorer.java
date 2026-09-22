package com.ssafy.aicc.evaluation.application;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.ssafy.aicc.evaluation.application.ArtworkCreatorLookup.ArtworkCreator;
import com.ssafy.aicc.evaluation.application.MonthlyRatingCalculator.RankedMonthlyArtwork;

/**
 * 그 달 작품 순위를 창작자 점수로 묶는다.
 *
 * <pre>
 * score = (20경기↑ 작품의 상위 3작 레이팅, 모자란 자리는 초기 레이팅) / 3
 * 자격  = 20경기↑ 작품 1개 이상
 * </pre>
 *
 * <p><b>누적 규칙(3작 미만 제외)을 그대로 쓰지 않는다.</b> 목 데이터로 세어보니 스타일마다 3~4명만
 * 남았다 — 스타일 1이 작품 35개 중 3작 이상 가진 창작자 3명이다. 그 목록은 화면이 성립하지 않는다.
 * 월별은 한 달치라 작품이 훨씬 적으니 당연한 결과다. (2026-09-21 가상용님 제안)
 *
 * <p>모자란 자리를 초기 레이팅으로 채우는 것이 이 규칙의 핵심이다. 「많이 올린 사람이 유리」를
 * 막으면서 꾸준한 쪽이 이긴다.
 *
 * <pre>
 * 한 작품 1300  ->  (1300 + 1000 + 1000) / 3 = 1100
 * 세 작품 1150  ->  (1150 + 1150 + 1150) / 3 = 1150
 * </pre>
 *
 * <p>초기 레이팅은 Elo 출발점이라 「아직 근거 없음」이라는 뜻이 된다. 0으로 채우면 한 작품만 낸
 * 사람이 바닥으로 꺼지고, 실제 레이팅으로 채울 수는 없다 — 그 작품들은 자격이 없다.
 *
 * <p><b>평균은 정수 나눗셈이다.</b> 누적은 이 계산을 SQL에서 해서 {@code sum(bigint)}가 numeric을
 * 반환하는 문제에 걸렸는데(랭킹_기준.md §9), 월별은 레이팅이 테이블에 없어 Java에서 계산하므로
 * {@code long / long}이 그대로 0 방향 절단이다. 커서에 쓰는 값과 응답 값이 처음부터 같다.
 */
public final class MonthlyCreatorScorer {

	/** 평균에 쓰는 자리 수. 모자라면 초기 레이팅으로 채운다. */
	public static final int TOP_WORKS = 3;

	private final long initialRatingMilli;

	public MonthlyCreatorScorer(long initialRatingMilli) {
		this.initialRatingMilli = initialRatingMilli;
	}

	/**
	 * @param ranked   {@link MonthlyRatingCalculator#rank} 결과. 레이팅 내림차순으로 정렬돼 있어야 한다
	 * @param creators 작품 id → 창작자. 숨김·내려간 작품도 들어 있어야 한다
	 * @param votes    작품 id → 그 달 표 수
	 * @return 점수 내림차순, 같으면 창작자 id 오름차순
	 */
	public List<ScoredCreator> score(
			List<RankedMonthlyArtwork> ranked,
			Map<Long, ArtworkCreator> creators,
			Map<Long, Long> votes) {

		// ranked 가 레이팅 내림차순이므로 순서대로 담으면 각 창작자의 작품도 내림차순이 된다.
		Map<Long, Accumulator> byCreator = new LinkedHashMap<>();
		for (RankedMonthlyArtwork row : ranked) {
			ArtworkCreator creator = creators.get(row.artworkId());
			if (creator == null) {
				// 작품이 지워졌다. 점수에 넣을 근거가 없으므로 뺀다.
				continue;
			}
			byCreator
					.computeIfAbsent(creator.creatorId(), id -> new Accumulator(creator))
					.add(row, creator, votes.getOrDefault(row.artworkId(), 0L));
		}

		List<ScoredCreator> scored = new ArrayList<>(byCreator.size());
		for (Accumulator accumulator : byCreator.values()) {
			scored.add(accumulator.toScored(initialRatingMilli));
		}
		scored.sort(Comparator
				.comparingLong(ScoredCreator::scoreMilli).reversed()
				.thenComparingLong(ScoredCreator::creatorId));
		return scored;
	}

	/** 한 창작자의 그 달 성적을 모으는 동안의 상태. */
	private static final class Accumulator {

		private final ArtworkCreator creator;
		private final List<Long> ratingsDescending = new ArrayList<>();
		private long votes;
		private long matches;
		private int works;
		private Long topDisplayableArtworkId;

		private Accumulator(ArtworkCreator creator) {
			this.creator = creator;
		}

		private void add(RankedMonthlyArtwork row, ArtworkCreator of, long workVotes) {
			ratingsDescending.add(row.ratingMilli());
			votes += workVotes;
			matches += row.matchCount();
			works += 1;
			// ranked 가 레이팅 내림차순이라, 처음 만난 공개 작품이 그 창작자의 최고 공개 작품이다.
			// 숨긴 작품은 점수에는 들어가지만 썸네일로는 내보내지 않는다.
			if (topDisplayableArtworkId == null && of.displayable()) {
				topDisplayableArtworkId = row.artworkId();
			}
		}

		private ScoredCreator toScored(long initialRatingMilli) {
			long sum = 0L;
			for (int index = 0; index < TOP_WORKS; index++) {
				sum += index < ratingsDescending.size() ? ratingsDescending.get(index) : initialRatingMilli;
			}
			return new ScoredCreator(
					creator.creatorId(),
					creator.nickname(),
					creator.isMentor(),
					creator.profileImage(),
					sum / TOP_WORKS,
					votes,
					matches,
					works,
					topDisplayableArtworkId);
		}
	}

	/**
	 * 점수가 매겨진 창작자 한 명. 순위와 썸네일은 아직 붙지 않았다.
	 *
	 * @param scoreMilli 정렬에 쓰는 원값. 화면에 내보낼 때만 1000으로 나눈다
	 */
	public record ScoredCreator(
			long creatorId,
			String nickname,
			boolean isMentor,
			/** 프로필 사진 주소. 안 올렸으면 null */
			String profileImage,
			long scoreMilli,
			long votes,
			long matches,
			int works,
			Long topDisplayableArtworkId
	) {
	}
}
