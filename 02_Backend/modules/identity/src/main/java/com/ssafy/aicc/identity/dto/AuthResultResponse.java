package com.ssafy.aicc.identity.dto;

import com.ssafy.aicc.identity.application.CurrentUserResult;

/**
 * 가입·로그인 결과. 프론트 `AuthResultSchema` 와 1:1 이다.
 *
 * @param me            {@code GET /api/users/me} 와 같은 모양. 화면이 이 값을 세션 캐시에
 *                      그대로 넣으므로 모양이 다르면 새로고침 전까지 어긋난다
 * @param grantedTokens 가입 보상. <b>지금은 늘 null 이다</b> - 보상 지급은 체인 경로라
 *                      이번 범위가 아니다. 스키마가 nullable 이라 화면은 안 깨진다
 * @param isNewAccount  이번 요청으로 계정이 만들어졌는지. 가입이면 true, 로그인이면 false
 */
public record AuthResultResponse(
		CurrentUserResponse me,
		Integer grantedTokens,
		boolean isNewAccount
) {

	/** @param profileImageUrl 부르는 쪽이 풀어서 넘긴다. {@code ProfileImageService#urlOf} */
	public static AuthResultResponse of(CurrentUserResult me, String profileImageUrl, boolean isNewAccount) {
		return new AuthResultResponse(CurrentUserResponse.from(me, profileImageUrl), null, isNewAccount);
	}
}
