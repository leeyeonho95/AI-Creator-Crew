package com.ssafy.aicc.evaluation.game;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

/**
 * 프롬프트 게임 문제 뽑기.
 *
 * <p><b>오답 세 장은 같은 화풍에서 고른다.</b> 화풍이 섞이면 지문에 적힌 「수채」 한 낱말로
 * 그림을 안 보고도 걸러진다 — 프롬프트를 읽는 게임이 아니라 화풍 맞히기가 된다.
 *
 * <p><b>단서는 태그 낱말이다.</b> 지문 조각을 통째로 짚으면 그 작품과 무관한 장식까지 단서라고
 * 말하게 된다. 태그는 그 작품에 실제로 붙어 있어 갤러리에서 확인된다.
 */
public final class PromptQuizDrawer {

	/** 한 판의 문제 수. 화면의 「1 / 5」가 이 값이다. */
	public static final int QUIZ_COUNT = 5;

	/** 맞혔을 때 주는 토큰. 레이팅 게임과 달리 난이도를 가르지 않는다. */
	public static final int REWARD = 5;

	/** 보기 수. 정답 하나에 오답 셋. */
	public static final int CHOICES = 4;

	private PromptQuizDrawer() {
	}

	public static List<GameQuizItem> draw(Collection<GamePromptCandidate> candidates, Random random) {
		Map<Long, List<Long>> idsByStyle = candidates.stream()
				.collect(Collectors.groupingBy(
						GamePromptCandidate::styleTagId,
						Collectors.mapping(GamePromptCandidate::artworkId, Collectors.toList())));

		List<GamePromptCandidate> shuffled = new ArrayList<>(candidates);
		Collections.shuffle(shuffled, random);

		List<GameQuizItem> items = new ArrayList<>();
		for (GamePromptCandidate answer : shuffled) {
			if (items.size() >= QUIZ_COUNT) {
				break;
			}
			List<Long> wrong = new ArrayList<>(idsByStyle.getOrDefault(answer.styleTagId(), List.of()));
			wrong.remove(answer.artworkId());
			if (wrong.size() < CHOICES - 1) {
				// 같은 화풍에 낼 만한 오답이 모자라면 이 작품은 문제가 안 된다
				continue;
			}
			Collections.shuffle(wrong, random);

			List<Long> choices = new ArrayList<>(wrong.subList(0, CHOICES - 1));
			choices.add(answer.artworkId());
			Collections.shuffle(choices, random);

			items.add(GameQuizItem.prompt(choices, answer.artworkId(), answer.prompt(), cluesOf(answer.tags()), REWARD));
		}
		return items;
	}

	/** 앞의 태그 둘. 태그가 모자라면 있는 만큼만 준다 — 없는 단서를 지어내지 않는다. */
	static List<String> cluesOf(List<String> tags) {
		return tags.stream().limit(2).toList();
	}
}
