package com.ssafy.aicc.evaluation.game;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.ssafy.aicc.evaluation.application.ArtworkSummary;
import com.ssafy.aicc.evaluation.application.ArtworkSummaryLookup;

final class GameTestFixtures {

	private GameTestFixtures() {
	}

	static GameRatingCandidate rated(long artworkId, long styleTagId, long ratingPoints) {
		return new GameRatingCandidate(artworkId, styleTagId, ratingPoints * 1_000L);
	}

	static GamePromptCandidate prompted(long artworkId, long styleTagId, String prompt, String... tags) {
		return new GamePromptCandidate(artworkId, styleTagId, prompt, List.of(tags));
	}

	/** 요청한 id 를 그대로 돌려주는 조회기. 작품이 사라진 경우를 보려면 {@link #missing} 을 쓴다. */
	static ArtworkSummaryLookup lookup() {
		return ids -> ids.stream().collect(Collectors.toMap(id -> id, GameTestFixtures::summary));
	}

	/** {@code absent} 에 든 작품만 없는 조회기. */
	static ArtworkSummaryLookup missing(long absent) {
		return ids -> {
			Map<Long, ArtworkSummary> out = new LinkedHashMap<>();
			for (Long id : ids) {
				if (id != absent) {
					out.put(id, summary(id));
				}
			}
			return out;
		};
	}

	static ArtworkSummary summary(long artworkId) {
		// thumbUrl 과 mediumUrl 을 **다른 값으로** 둔다. 같은 값을 넣으면 둘을 바꿔 써도
		// 시험이 통과한다 — 랭킹 격자에 큰 그림이 가고 투표 화면에 썸네일이 가는 것이
		// 정확히 그 실수다.
		return new ArtworkSummary(artworkId, "제목 " + artworkId, "https://example.test/thumb/" + artworkId, "https://example.test/medium/" + artworkId, 1024, 1024, 1L, 99L, "남", false);
	}

	/** 화풍 하나에 레이팅을 촘촘히 깔아 어떤 난이도든 나오게 한다. */
	static List<GameRatingCandidate> wideStyle(long styleTagId, long firstId, int count) {
		List<GameRatingCandidate> out = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			out.add(rated(firstId + i, styleTagId, 800L + (i * 150L)));
		}
		return out;
	}

	static List<Long> idsOf(Collection<GameQuizItem> items) {
		return items.stream().flatMap(i -> i.choiceIds().stream()).toList();
	}
}
