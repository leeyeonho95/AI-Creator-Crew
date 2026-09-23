package com.ssafy.aicc.evaluation.application;

/**
 * 작품 랭킹 한 줄(api.md 3.2). 랭킹에는 경기 20회 이상만 오르므로 `rating`·`winRate`·`tier`가 늘 값이다.
 *
 * @param rank 정렬 위치. 1부터 시작하며 페이지마다 새로 계산한다
 */
public record RankedWork(
		long rank,
		long artworkId,
		/** 작품 이름. 없으면 화면이 번호로 떨어진다 */
		String title,
		String thumbUrl,
		int width,
		int height,
		int rating,
		long matchCount,
		double winRate,
		long creatorId,
		String creatorNickname,
		boolean creatorIsMentor,
		String tier
) {
}
