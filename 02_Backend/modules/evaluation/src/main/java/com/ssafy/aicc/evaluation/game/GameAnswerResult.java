package com.ssafy.aicc.evaluation.game;

import java.util.List;
import java.util.Map;

import com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome;

/**
 * 채점 결과. 두 게임이 한 record 를 쓰고, 화면에 나갈 때 종류에 맞는 칸만 뽑는다.
 *
 * <p><b>결과 조회 API 를 따로 두지 않는다.</b> 마지막 문제를 채점한 응답이 곧 최종 성적이다
 * ({@code done} 이 true). 한 번 더 부르게 하면 이미 끝난 판을 다시 물어야 한다.
 *
 * @param correct          이번 문제를 맞혔나
 * @param answerArtworkId  정답. <b>채점한 뒤에만 나간다</b>
 * @param ratings          레이팅 게임에서 두 작품의 실제 레이팅(점수 단위). 프롬프트 게임은 빈 map
 * @param gapPoints        레이팅 게임에서 두 작품의 점수차
 * @param clues            프롬프트 게임의 단서 낱말. 레이팅 게임은 빈 목록
 * @param accuracy         프롬프트 게임의 전체 정답률(0.0~1.0)
 * @param earned           이번 문제로 번 토큰. 틀렸으면 0
 * @param streak           연속 정답
 * @param correctCount     지금까지 맞힌 수
 * @param totalEarned      이번 판 누계
 * @param total            이번 판의 총 문제 수
 * @param done             마지막 문제였다
 * @param reward           판이 끝났을 때만 있는 실제 토큰 지급 결과(결정 #33). {@code totalEarned} 는 채점으로 얻은 점수이고
 *                         실제로 나간 토큰은 이것이다 — 제재·지갑 없음·장애로 보류되면 사유가 담긴다. 끝나지 않았으면 null
 */
public record GameAnswerResult(
		boolean correct,
		long answerArtworkId,
		Map<Long, Long> ratings,
		long gapPoints,
		List<String> clues,
		double accuracy,
		int earned,
		int streak,
		int correctCount,
		int totalEarned,
		int total,
		boolean done,
		RewardOutcome reward
) {
}
