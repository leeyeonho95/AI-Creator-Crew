package com.ssafy.aicc.evaluation.dto;

import java.util.List;

import com.ssafy.aicc.evaluation.application.PlayFinishResult;
import com.ssafy.aicc.evaluation.application.PlayFinishResult.PickedArtwork;

/**
 * 세션 완료 결과(api.md 2.6). 창작자는 gallery의 `WorkDetailResponse.creator`와 같은 객체 형태다
 * (artwork-integration.md 1.1의 계약 조정). `handle` 컬럼이 없으므로 `creatorHandle`은 쓰지 않는다.
 */
public record PlayFinishResponse(
		int pairsDone,
		long tokensEarned,
		long tokenBalance,
		String withheldReason,
		List<PickedView> picked
) {

	public static PlayFinishResponse from(PlayFinishResult result) {
		return new PlayFinishResponse(
				result.pairsDone(),
				result.tokensEarned(),
				result.tokenBalance(),
				result.withheldReason(),
				result.picked().stream().map(PickedView::from).toList());
	}

	/**
	 * @param thumbUrl 별도 썸네일 파생본이 아직 없어 원본의 Presigned GET URL과 같다
	 * @param rating   경기 10회 미만이면 null이다(RTG-02)
	 */
	public record PickedView(
			String workId,
			String thumbUrl,
			int width,
			int height,
			CreatorView creator,
			Integer rating
	) {

		static PickedView from(PickedArtwork artwork) {
			return new PickedView(
					String.valueOf(artwork.artworkId()),
					artwork.thumbUrl(),
					artwork.width(),
					artwork.height(),
					new CreatorView(String.valueOf(artwork.creatorId()), artwork.creatorNickname(),
							artwork.creatorIsMentor()),
					artwork.rating());
		}
	}

	public record CreatorView(String userId, String nickname, boolean isMentor) {
	}
}
