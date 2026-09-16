package com.ssafy.aicc.evaluation.application;

/**
 * 결과·랭킹·검증 화면에 쓰는 공개 작품 요약. 창작자 표현은 gallery의 DTO 형태(userId, nickname, isMentor)를 따른다.
 * 블라인드 DTO는 이 중 artworkId, mediumUrl, width, height 넷만 뽑아 만든다.
 */
public record ArtworkSummary(
		long artworkId,
		String mediumUrl,
		int width,
		int height,
		long styleTagId,
		long creatorId,
		String creatorNickname,
		boolean creatorIsMentor
) {
}
