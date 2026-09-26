package com.ssafy.aicc.identity.token;

import com.ssafy.aicc.common.security.AccessTokenPrincipalFactory;
import com.ssafy.aicc.common.security.InvalidAccessTokenException;
import com.ssafy.aicc.common.security.VerifiedAccessToken;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;

/**
 * 검증된 Access Token 을 {@link TokenSubject} 로 바꾼다. Identity 컨트롤러가
 * {@code @AuthenticationPrincipal TokenSubject} 로 받으므로 인증 주체가 이 타입이어야 한다.
 */
public final class TokenSubjectFactory implements AccessTokenPrincipalFactory {

	@Override
	public TokenSubject create(VerifiedAccessToken token) {
		TokenSubject subject;
		try {
			subject = new TokenSubject(
					token.userId(),
					UserRole.valueOf(token.role()),
					UserStatus.valueOf(token.status())
			);
		} catch (IllegalArgumentException exception) {
			throw new InvalidAccessTokenException("Invalid token subject", exception);
		}
		if (subject.status() != UserStatus.ACTIVE) {
			throw new InvalidAccessTokenException("Inactive users cannot receive tokens");
		}
		return subject;
	}
}
