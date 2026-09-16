package com.ssafy.aicc.evaluation.application;

import java.util.List;

/**
 * 세션 완료 결과(api.md 2.6). 창작자와 Rating이 처음 공개되는 지점이다(VOT-12).
 *
 * @param withheldReason 지급이 보류된 이유. 정상 지급이면 null이다
 * @param picked         이 세션에서 고른 작품들. 투표한 순서다
 */
public record PlayFinishResult(
		int pairsDone,
		long tokensEarned,
		long tokenBalance,
		String withheldReason,
		List<PickedArtwork> picked
) {

	public PlayFinishResult {
		picked = picked == null ? List.of() : List.copyOf(picked);
	}

	/**
	 * pick이 한 번도 없던 세션. 보상을 청구하지도 않았으므로 보류 사유도 없다.
	 * {@code REWARD_NOT_CONNECTED}를 주면 프론트가 "지급이 보류됐다"고 안내하게 된다.
	 */
	static PlayFinishResult empty() {
		return new PlayFinishResult(0, 0L, 0L, null, List.of());
	}

	/**
	 * 결과 화면의 공개 작품 요약.
	 *
	 * @param rating 경기 10회 미만이면 null이다(RTG-02)
	 */
	public record PickedArtwork(
			long artworkId,
			String thumbUrl,
			int width,
			int height,
			long creatorId,
			String creatorNickname,
			boolean creatorIsMentor,
			Integer rating
	) {
	}
}
