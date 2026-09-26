package com.ssafy.aicc.identity.application;

import org.springframework.stereotype.Service;

import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.InvalidAuthTokenException;
import com.ssafy.aicc.identity.token.IssuedTokenPair;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * 토큰 갱신. <b>회전할 때마다 DB 의 계정 상태를 다시 확인한다.</b>
 *
 * <p>전에는 옛 Refresh Token 안의 status 클레임으로 새 토큰을 만들었다. 그래서 계정을 정지해도
 * 갱신만 계속하면 로그인이 유지됐고, 회전할 때마다 만료가 연장돼 기한도 없었다.
 *
 * <p>이제 정지·탈퇴했거나 사라진 사용자는 그 세션을 폐기하고 거절한다. 이미 발급된 Access Token 은
 * 만료까지(최대 15분) 통과한다 — 요청마다 Identity 를 부르지 않는다는 원칙과 맞바꾼 것이다
 * ({@code features/identity/msa-identity-service.md} §5.5).
 */
@Service
public class TokenRefreshService {

	private final JwtAuthTokenService tokens;
	private final CurrentUserQueryService users;

	public TokenRefreshService(JwtAuthTokenService tokens, CurrentUserQueryService users) {
		this.tokens = tokens;
		this.users = users;
	}

	public IssuedTokenPair refresh(String refreshToken) {
		long userId = tokens.refreshTokenOwner(refreshToken);
		CurrentUserResult user = users.findUser(userId).orElse(null);
		if (user == null || user.status() != UserStatus.ACTIVE) {
			// 다음 요청에서 같은 토큰으로 다시 오지 않게 세션을 지운다
			tokens.revoke(refreshToken);
			throw new InvalidAuthTokenException("Inactive users cannot refresh tokens");
		}
		return tokens.rotate(refreshToken, new TokenSubject(user.userId(), user.role(), user.status()));
	}
}
