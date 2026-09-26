package com.ssafy.aicc.evaluation.dto;

import com.ssafy.aicc.evaluation.application.RankedCreator;

/**
 * 창작자 랭킹 한 줄(api.md 3.3).
 *
 * <p>명세 초안은 `handle`과 `nickname`을 평면 필드로 두었지만 `users`에 `handle` 컬럼이 없다.
 * artwork-integration.md 1.1에서 창작자 표현을 gallery와 같은 객체로 맞추기로 했고, 1절 정의와
 * 2.6·3.2가 이미 그 형태다. 3.3만 남아 있던 것을 이 커밋에서 맞췄다.
 *
 * @param countedWorks 평균에 들어간 작품 수. 현재 규칙(상위 3작, 3작 미만 제외)에서는 항상 3이다
 * @param topWorkId    대표 작품. 자격 작품이 전부 숨김·내려간 상태면 null이다
 */
public record RankedCreatorResponse(
		long rank,
		CreatorView creator,
		int score,
		String tier,
		int countedWorks,
		/** 프로필 사진. 안 올린 사람은 null 이고 화면이 닉네임 첫 글자로 떨어진다 */
		String profileImage,
		String topWorkId,
		String topThumbUrl
) {

	public static RankedCreatorResponse from(RankedCreator creator) {
		return new RankedCreatorResponse(
				creator.rank(),
				new CreatorView(String.valueOf(creator.creatorId()), creator.nickname(), creator.isMentor()),
				creator.score(),
				creator.tier(),
				creator.countedWorks(),
				creator.profileImage(),
				creator.topWorkId() == null ? null : String.valueOf(creator.topWorkId()),
				creator.topThumbUrl());
	}

	public record CreatorView(String userId, String nickname, boolean isMentor) {
	}
}
