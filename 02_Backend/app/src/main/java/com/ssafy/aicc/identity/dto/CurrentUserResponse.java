package com.ssafy.aicc.identity.dto;

import com.ssafy.aicc.identity.application.CurrentUserResult;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;

public record CurrentUserResponse(
		String id,
		String nickname,
		String handle,
		UserRole role,
		UserStatus status,
		String walletAddress,
		/**
		 * 네브바 아바타가 이 값을 쓴다. 안 올렸으면 null 이고 그건 정상이다.
		 *
		 * <p><b>서명된 주소라 만료된다.</b> 화면이 오래 열려 있으면 깨질 수 있는데, 세션은
		 * 어차피 주기적으로 다시 읽으므로 그때 새 주소가 온다. DB 에는 키만 있다.
		 */
		String profileImage
) {

	/**
	 * @param profileImageUrl 이미 풀어놓은 주소. 여기서 만들 수 없다 — 리졸버가 artwork
	 *                        모듈에 있고 이 레코드는 정적 팩토리다
	 */
	public static CurrentUserResponse from(CurrentUserResult result, String profileImageUrl) {
		return new CurrentUserResponse(
				result.userId().toString(),
				result.nickname(),
				result.handle(),
				result.role(),
				result.status(),
				result.walletAddress(),
				profileImageUrl
		);
	}
}
