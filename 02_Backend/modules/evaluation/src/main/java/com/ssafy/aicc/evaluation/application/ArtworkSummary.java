package com.ssafy.aicc.evaluation.application;

/**
 * 결과·랭킹·검증 화면에 쓰는 공개 작품 요약. 창작자 표현은 gallery의 DTO 형태(userId, nickname, isMentor)를 따른다.
 * 블라인드 DTO는 이 중 artworkId, mediumUrl, width, height 넷만 뽑아 만든다.
 */
public record ArtworkSummary(
		long artworkId,
		/**
		 * 격자 화면용. 랭킹 목록과 투표 완료 화면이 쓴다.
		 *
		 * <p>{@link #mediumUrl} 과 <b>나눠 두는 이유</b>는 이 레코드가 두 종류의 화면을 먹이기
		 * 때문이다. 투표는 두 장을 나란히 크게 보고 랭킹은 한 쪽에 20장을 깐다 — 같은 URL 을
		 * 주면 한쪽은 화질이 모자라거나 다른 쪽이 과하게 받는다.
		 */
		String thumbUrl,
		/** 한 장을 크게 보는 화면용. 투표 비교 화면이 쓴다. */
		String mediumUrl,
		int width,
		int height,
		long styleTagId,
		long creatorId,
		String creatorNickname,
		boolean creatorIsMentor
) {
}
