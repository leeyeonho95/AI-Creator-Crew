package com.ssafy.aicc.evaluation.dto;

import com.ssafy.aicc.evaluation.application.RankedMonthlyCreator;

/**
 * 월별 창작자 랭킹 한 줄의 HTTP 표현.
 *
 * <p>프론트 계약은 `MonthlyCreatorRankRowSchema`다. 다만 두 가지가 다르다 — 협의해서 바꾼 것이다
 * (2026-09-21 가상용님).
 *
 * <ul>
 *   <li>`handle`을 보내지 않는다. `users`에 그 컬럼이 없고, 화면이 그걸로 프로필 링크를 걸면
 *       서버를 붙이는 순간 깨진다. 누적 랭킹과 같이 {@code creator.userId}를 쓴다
 *   <li>작품 쪽 {@code rating}과 달리 {@code score}다. 상위 3작 평균이라 Elo 레이팅이 아니고,
 *       누적 창작자 랭킹도 {@code score}를 쓴다
 * </ul>
 *
 * <p>{@code profileImage}는 <b>누적 창작자 랭킹과 같이</b> 보낸다. 한동안 둘 다 안 보냈는데,
 * 사람을 고르는 목록에서 얼굴이 빠지면 닉네임 첫 글자만 스무 줄이 늘어선다. 둘을 같이 넣어야
 * 두 화면이 안 갈린다.
 *
 * @param works 그 달 20경기를 채운 작품 수. 평균에 들어간 수가 아니다
 */
public record MonthlyRankedCreatorResponse(
		long rank,
		RankedWorkResponse.CreatorView creator,
		int score,
		long votes,
		long matches,
		int works,
		/** 프로필 사진. 안 올린 사람은 null */
		String profileImage,
		String topWorkId,
		String topThumbUrl
) {

	public static MonthlyRankedCreatorResponse from(RankedMonthlyCreator creator) {
		return new MonthlyRankedCreatorResponse(
				creator.rank(),
				new RankedWorkResponse.CreatorView(
						String.valueOf(creator.creatorId()),
						creator.nickname(),
						creator.isMentor()),
				creator.score(),
				creator.votes(),
				creator.matches(),
				creator.works(),
				creator.profileImage(),
				creator.topWorkId() == null ? null : String.valueOf(creator.topWorkId()),
				creator.topThumbUrl());
	}
}
