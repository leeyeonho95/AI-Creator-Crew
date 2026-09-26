package com.ssafy.aicc.evaluation.dto;

import java.util.List;

import com.ssafy.aicc.evaluation.application.ArtworkSummary;
import com.ssafy.aicc.evaluation.game.GameQuizView;

/**
 * SC-10 이 프롬프트의 결과는. <b>정답도 단서도 들어 있지 않다</b> — 단서는 채점한 뒤에 준다.
 *
 * <p>보기는 넷이고 순서는 서버가 이미 섞었다. 화면이 다시 섞으면 새로고침마다 자리가 바뀐다.
 */
public record PromptQuizResponse(
		String quizId,
		int index,
		int total,
		int reward,
		String prompt,
		List<ChoiceView> choices
) {

	/** 넉 장을 한 화면에 늘어놓으므로 썸네일이면 된다. */
	public record ChoiceView(String workId, String thumbUrl) {

		static ChoiceView from(ArtworkSummary summary) {
			return new ChoiceView(String.valueOf(summary.artworkId()), summary.mediumUrl());
		}
	}

	public static PromptQuizResponse from(GameQuizView view) {
		return new PromptQuizResponse(
				view.quizId(),
				view.index(),
				view.total(),
				view.reward(),
				view.prompt(),
				view.choices().stream().map(ChoiceView::from).toList());
	}
}
