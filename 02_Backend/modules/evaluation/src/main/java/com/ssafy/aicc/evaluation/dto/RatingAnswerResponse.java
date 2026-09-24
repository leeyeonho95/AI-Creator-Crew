package com.ssafy.aicc.evaluation.dto;

import java.util.LinkedHashMap;
import java.util.Map;

import com.ssafy.aicc.evaluation.game.GameAnswerResult;

/**
 * SC-09 채점 결과. <b>여기서 처음 정답이 나간다.</b>
 *
 * <p>{@code done} 이 true 인 응답이 곧 최종 성적이다 — 결과 조회 API 를 따로 두지 않는다.
 *
 * @param ratings 작품별 실제 레이팅. 「1,412 대 1,388」을 보여주려면 둘 다 있어야 한다
 * @param gap     두 작품의 점수차. 난이도를 설명하는 값이다
 */
public record RatingAnswerResponse(
		boolean correct,
		String winnerId,
		Map<String, Long> ratings,
		long gap,
		int earned,
		int streak,
		int correctCount,
		int totalEarned,
		int total,
		boolean done,
		/** 마지막 문제의 응답에만 있다. 그 전에는 null */
		GameRewardResponse reward
) {

	public static RatingAnswerResponse from(GameAnswerResult result) {
		Map<String, Long> ratings = new LinkedHashMap<>();
		result.ratings().forEach((artworkId, points) -> ratings.put(String.valueOf(artworkId), points));

		return new RatingAnswerResponse(
				result.correct(),
				String.valueOf(result.answerArtworkId()),
				ratings,
				result.gapPoints(),
				result.earned(),
				result.streak(),
				result.correctCount(),
				result.totalEarned(),
				result.total(),
				result.done(),
				GameRewardResponse.from(result.reward()));
	}
}
