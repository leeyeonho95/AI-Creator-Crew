package com.ssafy.aicc.common.security;

/**
 * 검증된 Access Token 을 컨트롤러가 받을 인증 주체로 바꾼다.
 *
 * <p>Identity 는 자기 {@code TokenSubject} 를 만드는 구현을 쓴다. 다른 서비스는
 * {@link #standard()} 로 충분하다 — 컨트롤러가 {@link AuthenticatedPrincipal} 만 받기 때문이다.
 */
@FunctionalInterface
public interface AccessTokenPrincipalFactory {

	/**
	 * @throws InvalidAccessTokenException 이 토큰으로 인증하면 안 될 때
	 */
	AuthenticatedPrincipal create(VerifiedAccessToken token);

	static AccessTokenPrincipalFactory standard() {
		return token -> {
			if (!AccessTokenClaims.ACTIVE_STATUS.equals(token.status())) {
				throw new InvalidAccessTokenException("Inactive users cannot use tokens");
			}
			return new AccessTokenPrincipal(token.userId(), token.role());
		};
	}
}
