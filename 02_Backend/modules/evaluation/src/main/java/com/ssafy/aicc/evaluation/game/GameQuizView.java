package com.ssafy.aicc.evaluation.game;

import java.util.List;

import com.ssafy.aicc.evaluation.application.ArtworkSummary;

/**
 * 화면에 내려보낼 문제 하나. <b>정답은 들어 있지 않다.</b>
 *
 * @param quizId     이 문제의 식별자. 화면이 채점 결과를 이 값에 묶어 둔다
 * @param index      1부터. 「{index} / {total}」로 보여준다
 * @param difficulty 레이팅 게임에서만 뜻이 있다
 * @param reward     맞혔을 때 주는 토큰
 * @param choices    보기. 순서는 이미 섞여 있으니 화면이 다시 섞지 않는다
 * @param prompt     프롬프트 게임의 지문. 레이팅 게임은 null
 * @param clues      <b>문제를 낼 때는 비어 있다.</b> 단서는 채점한 뒤에 공개한다
 */
public record GameQuizView(
		String quizId,
		int index,
		int total,
		GameDifficulty difficulty,
		int reward,
		List<ArtworkSummary> choices,
		String prompt,
		List<String> clues
) {
}
