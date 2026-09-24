package com.ssafy.aicc.evaluation.dto;

import java.util.List;

import com.ssafy.aicc.evaluation.game.GameAnswerResult;

/**
 * SC-10 채점 결과.
 *
 * @param clues    어느 낱말이 단서였는지. <b>이게 없으면 그냥 찍기 게임이다</b>
 * @param accuracy 이 문제의 전체 정답률(0.0~1.0). 내 성적이 아니라 모두의 성적이다
 */
public record PromptAnswerResponse(
		boolean correct,
		String answerId,
		List<String> clues,
		double accuracy,
		int earned,
		int correctCount,
		int totalEarned,
		int total,
		boolean done,
		/** 마지막 문제의 응답에만 있다. 그 전에는 null */
		GameRewardResponse reward
) {

	public static PromptAnswerResponse from(GameAnswerResult result) {
		return new PromptAnswerResponse(
				result.correct(),
				String.valueOf(result.answerArtworkId()),
				result.clues(),
				result.accuracy(),
				result.earned(),
				result.correctCount(),
				result.totalEarned(),
				result.total(),
				result.done(),
				GameRewardResponse.from(result.reward()));
	}
}
