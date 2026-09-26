package com.ssafy.aicc.evaluation.dto;

import com.ssafy.aicc.evaluation.application.RankedWork;

/**
 * 작품 랭킹 한 줄(api.md 3.2). 창작자는 gallery와 같은 객체 형태다(artwork-integration.md 1.1).
 *
 * @param thumbUrl 별도 썸네일 파생본이 없어 원본의 Presigned GET URL과 같다
 */
public record RankedWorkResponse(
		long rank,
		String workId,
		/** 작품 이름. 화면이 이걸 못 받으면 「작품 124」처럼 번호를 이름 자리에 적는다 */
		String title,
		String thumbUrl,
		int width,
		int height,
		int rating,
		long matchCount,
		double winRate,
		CreatorView creator,
		String tier
) {

	public static RankedWorkResponse from(RankedWork work) {
		return new RankedWorkResponse(
				work.rank(),
				String.valueOf(work.artworkId()),
				work.title(),
				work.thumbUrl(),
				work.width(),
				work.height(),
				work.rating(),
				work.matchCount(),
				work.winRate(),
				new CreatorView(String.valueOf(work.creatorId()), work.creatorNickname(), work.creatorIsMentor()),
				work.tier());
	}

	public record CreatorView(String userId, String nickname, boolean isMentor) {
	}
}
