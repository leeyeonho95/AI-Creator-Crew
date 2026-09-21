package com.ssafy.aicc.evaluation.game;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 레이팅 게임 문제 뽑기.
 *
 * <p><b>난이도를 정해 놓고 그 난이도에 맞는 쌍을 찾는다.</b> 아무 쌍이나 뽑으면 레이팅 분포상
 * 대부분 「쉬움」이 나와 일곱 문제가 다 싱겁다.
 *
 * <p><b>한 쌍은 같은 화풍 안에서 고른다.</b> 레이팅은 화풍 안에서만 쌓이므로
 * (`/api/rankings/works` 가 style 을 요구하는 것과 같은 이유) 화풍이 다른 둘의 레이팅을 견주는
 * 것은 비교가 아니다. 화면은 화풍을 안 고르지만 쌍 안에서는 맞춘다.
 *
 * <p>목 구현({@code fixtures.ts} 의 {@code pickPair})은 목록 앞에서부터 찾아 늘 같은 쌍이
 * 나왔다. 여기서는 섞는다 — 같은 문제가 매번 나오면 외우면 그만이다.
 */
public final class RatingQuizDrawer {

	/** 한 판의 문제 수와 난이도 차례. 화면의 「1 / 7」이 이 길이다. */
	public static final List<GameDifficulty> WANTED = List.of(
			GameDifficulty.EASY,
			GameDifficulty.HARD,
			GameDifficulty.NORMAL,
			GameDifficulty.HARD,
			GameDifficulty.NORMAL,
			GameDifficulty.EASY,
			GameDifficulty.HARD);

	private RatingQuizDrawer() {
	}

	/**
	 * @param candidates 화풍을 가리지 않은 후보 전부. 화풍별로 나누는 일은 여기서 한다
	 * @return 뽑힌 문제. 후보가 모자라면 {@link #WANTED} 보다 짧을 수 있고, 하나도 못 만들면 빈 목록이다
	 */
	public static List<GameQuizItem> draw(Collection<GameRatingCandidate> candidates, Random random) {
		Map<Long, List<GameRatingCandidate>> byStyle = candidates.stream()
				.collect(Collectors.groupingBy(GameRatingCandidate::styleTagId));

		Set<Long> used = new HashSet<>();
		List<GameQuizItem> items = new ArrayList<>();

		for (GameDifficulty wanted : WANTED) {
			GameQuizItem picked = pick(byStyle, wanted, used, random);
			if (picked == null) {
				continue;
			}
			used.addAll(picked.choiceIds());
			items.add(picked);
		}
		return items;
	}

	/** 한 작품은 판에 한 번만 나온다 — 같은 그림이 두 번 나오면 앞 문제의 답이 단서가 된다. */
	private static GameQuizItem pick(
			Map<Long, List<GameRatingCandidate>> byStyle,
			GameDifficulty wanted,
			Set<Long> used,
			Random random
	) {
		List<Long> styles = new ArrayList<>(byStyle.keySet());
		java.util.Collections.shuffle(styles, random);

		for (Long styleTagId : styles) {
			List<GameRatingCandidate> pool = byStyle.get(styleTagId).stream()
					.filter(c -> !used.contains(c.artworkId()))
					.collect(Collectors.toCollection(ArrayList::new));
			java.util.Collections.shuffle(pool, random);

			for (int i = 0; i < pool.size(); i++) {
				for (int j = i + 1; j < pool.size(); j++) {
					GameRatingCandidate a = pool.get(i);
					GameRatingCandidate b = pool.get(j);
					long gap = a.gapPointsTo(b);
					if (GameDifficulty.fromGapPoints(gap) != wanted) {
						continue;
					}
					long answer = a.ratingMilli() >= b.ratingMilli() ? a.artworkId() : b.artworkId();
					List<Long> choices = new ArrayList<>(List.of(a.artworkId(), b.artworkId()));
					java.util.Collections.shuffle(choices, random);
					Map<Long, Long> ratings = Map.of(
							a.artworkId(), a.ratingPoints(),
							b.artworkId(), b.ratingPoints());
					return GameQuizItem.rating(choices, answer, gap, ratings);
				}
			}
		}
		return null;
	}
}
