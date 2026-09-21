package com.ssafy.aicc.evaluation.game;

import java.util.List;
import java.util.Map;

/**
 * 판을 열 때 한 번에 뽑아 두는 문제 하나.
 *
 * <p><b>정답을 세션에 들고 있는다.</b> 문제를 낼 때마다 다시 뽑으면 같은 문제를 두 번 물었을 때
 * 답이 달라진다. 화면은 새로고침해도 같은 문제를 봐야 한다.
 *
 * <p><b>이 값은 절대 응답에 실리지 않는다.</b> 응답 DTO 는 {@code answerArtworkId} 를 채점
 * 뒤에만 담는다. 문제를 내려줄 때 함께 보내면 개발자 도구에서 그대로 보인다.
 *
 * @param choiceIds         보기. 레이팅 게임은 둘, 프롬프트 게임은 넷이며 순서는 이미 섞여 있다
 * @param answerArtworkId   정답 작품
 * @param difficulty        레이팅 게임에서만 뜻이 있다. 프롬프트 게임은 항상 {@code NORMAL} 이고
 *                          보상은 {@link #reward} 를 쓴다
 * @param gapPoints         레이팅 게임에서 두 작품의 점수차. 채점 결과에 그대로 보여준다
 * @param ratingPoints      레이팅 게임에서 보기별 실제 레이팅(점수 단위). 정답을 공개할 때
 *                          「1,412 대 1,388」로 보여주므로 차이만으로는 모자란다.
 *                          프롬프트 게임은 빈 map
 * @param reward            맞혔을 때 주는 토큰
 * @param prompt            프롬프트 게임의 지문. 레이팅 게임은 null
 * @param clues             프롬프트 게임의 단서 낱말. 레이팅 게임은 빈 목록
 */
public record GameQuizItem(
		List<Long> choiceIds,
		long answerArtworkId,
		GameDifficulty difficulty,
		long gapPoints,
		Map<Long, Long> ratingPoints,
		int reward,
		String prompt,
		List<String> clues
) {

	public GameQuizItem {
		if (choiceIds == null || choiceIds.isEmpty()) {
			throw new IllegalArgumentException("choiceIds must not be empty");
		}
		if (!choiceIds.contains(answerArtworkId)) {
			throw new IllegalArgumentException("정답이 보기에 없다: " + answerArtworkId);
		}
		choiceIds = List.copyOf(choiceIds);
		clues = clues == null ? List.of() : List.copyOf(clues);
		ratingPoints = ratingPoints == null ? Map.of() : Map.copyOf(ratingPoints);
	}

	public static GameQuizItem rating(List<Long> choiceIds, long answerArtworkId, long gapPoints, Map<Long, Long> ratingPoints) {
		GameDifficulty difficulty = GameDifficulty.fromGapPoints(gapPoints);
		return new GameQuizItem(
				choiceIds, answerArtworkId, difficulty, gapPoints, ratingPoints, difficulty.reward(), null, List.of());
	}

	public static GameQuizItem prompt(List<Long> choiceIds, long answerArtworkId, String prompt, List<String> clues, int reward) {
		return new GameQuizItem(
				choiceIds, answerArtworkId, GameDifficulty.NORMAL, 0L, Map.of(), reward, prompt, clues);
	}

	public boolean isCorrect(long pickedArtworkId) {
		return answerArtworkId == pickedArtworkId;
	}
}
