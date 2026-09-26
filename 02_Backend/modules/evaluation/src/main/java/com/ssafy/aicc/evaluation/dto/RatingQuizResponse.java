package com.ssafy.aicc.evaluation.dto;

import java.util.List;

import com.ssafy.aicc.evaluation.application.ArtworkSummary;
import com.ssafy.aicc.evaluation.game.GameQuizView;

/**
 * SC-09 어느 쪽이 레이팅이 높을까. <b>정답은 들어 있지 않다.</b>
 *
 * <p>{@code works} 는 반드시 두 장이다 — 화면이 왼쪽·오른쪽 액자로 그린다.
 */
public record RatingQuizResponse(
		String quizId,
		int index,
		int total,
		String difficulty,
		int reward,
		List<WorkView> works
) {

	/** 크게 보여주므로 썸네일이 아니라 {@code mediumUrl} 이다. */
	public record WorkView(String workId, String mediumUrl, int width, int height) {

		static WorkView from(ArtworkSummary summary) {
			return new WorkView(
					String.valueOf(summary.artworkId()),
					summary.mediumUrl(),
					summary.width(),
					summary.height());
		}
	}

	public static RatingQuizResponse from(GameQuizView view) {
		return new RatingQuizResponse(
				view.quizId(),
				view.index(),
				view.total(),
				view.difficulty().label(),
				view.reward(),
				view.choices().stream().map(WorkView::from).toList());
	}
}
