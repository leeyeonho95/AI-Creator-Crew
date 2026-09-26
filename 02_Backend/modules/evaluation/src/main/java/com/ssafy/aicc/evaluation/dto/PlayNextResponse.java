package com.ssafy.aicc.evaluation.dto;

import java.util.List;

import com.ssafy.aicc.evaluation.application.BlindPair;

/**
 * 다음 비교 쌍(api.md 2.4). 후보가 소진됐거나 목표 수에 도달했으면 `pairs`가 빈 배열이고,
 * 프론트는 그때 `finish`를 부른다.
 */
public record PlayNextResponse(List<PairView> pairs) {

	public static PlayNextResponse from(List<BlindPair> pairs) {
		return new PlayNextResponse(pairs.stream().map(PairView::from).toList());
	}

	public record PairView(String pairId, BlindWorkView a, BlindWorkView b) {

		static PairView from(BlindPair pair) {
			return new PairView(pair.pairId(), BlindWorkView.from(pair.left()), BlindWorkView.from(pair.right()));
		}
	}

	/** 블라인드 작품 객체. 필드는 넷뿐이고 창작자·Rating·태그는 넣지 않는다(api.md 1절). */
	public record BlindWorkView(String workId, String mediumUrl, int width, int height) {

		static BlindWorkView from(BlindPair.BlindArtwork artwork) {
			return new BlindWorkView(
					String.valueOf(artwork.artworkId()), artwork.mediumUrl(), artwork.width(), artwork.height());
		}
	}
}
