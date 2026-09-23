package com.ssafy.aicc.evaluation.dto;

import com.ssafy.aicc.evaluation.application.RankedMonthlyWork;

/**
 * 월별 작품 랭킹 한 줄의 HTTP 표현.
 *
 * <p>프론트 계약은 `01_Frontend/src/shared/api/schema.ts`의 `MonthlyRankRowSchema`다.
 * `creator`는 누적 랭킹과 같은 모양(`userId`·`nickname`·`isMentor`)을 쓴다.
 *
 * <p>누적 랭킹({@link RankedWorkResponse})에 있는 `winRate`·`tier`는 넣지 않았다. 화면이
 * 「25표 / 30전」을 보여주므로 `votes`·`matches`가 그 자리를 대신한다.
 *
 * @param rating  그 달 레이팅. <b>이것이 정렬 기준이다</b>
 * @param votes   그 달에 선택된 횟수. 보조 지표이며 정렬에 쓰지 않는다
 * @param matches 그 달 경기 수
 */
public record MonthlyRankedWorkResponse(
		long rank,
		String workId,
		/** 작품 이름. 누적 랭킹과 같은 자리다 */
		String title,
		String thumbUrl,
		int width,
		int height,
		int rating,
		long votes,
		long matches,
		RankedWorkResponse.CreatorView creator
) {

	public static MonthlyRankedWorkResponse from(RankedMonthlyWork work) {
		return new MonthlyRankedWorkResponse(
				work.rank(),
				String.valueOf(work.artworkId()),
				work.title(),
				work.thumbUrl(),
				work.width(),
				work.height(),
				work.rating(),
				work.votes(),
				work.matches(),
				new RankedWorkResponse.CreatorView(
						String.valueOf(work.creatorId()),
						work.creatorNickname(),
						work.creatorIsMentor()));
	}
}
