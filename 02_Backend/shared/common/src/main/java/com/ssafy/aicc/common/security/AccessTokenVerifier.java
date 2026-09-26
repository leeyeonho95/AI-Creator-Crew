package com.ssafy.aicc.common.security;

import java.util.List;
import java.util.Objects;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * Access Token 을 로컬에서 검증한다. 요청마다 Identity 를 부르지 않는다.
 *
 * <p>서명 알고리즘은 주입된 {@link JwtDecoder} 가 정한다. 만료·유효 시작 시각도 디코더의
 * 기본 검증이 본다. 여기서는 발급자·대상·토큰 종류와 필수 클레임을 확인한다.
 */
public final class AccessTokenVerifier {

	private final JwtDecoder decoder;
	private final String issuer;
	private final String audience;

	public AccessTokenVerifier(JwtDecoder decoder, String issuer, String audience) {
		this.decoder = Objects.requireNonNull(decoder, "decoder");
		this.issuer = requireText(issuer, "issuer");
		this.audience = requireText(audience, "audience");
	}

	public VerifiedAccessToken verify(String token) {
		Jwt jwt = decode(token);
		List<String> audiences = jwt.getAudience();
		if (!issuer.equals(jwt.getClaimAsString(JwtClaimNames.ISS))
				|| audiences == null
				|| !audiences.contains(audience)
				|| !AccessTokenClaims.ACCESS.equals(jwt.getClaimAsString(AccessTokenClaims.TOKEN_TYPE))) {
			throw new InvalidAccessTokenException("Invalid token claims");
		}
		return new VerifiedAccessToken(
				userId(jwt),
				requiredClaim(jwt, AccessTokenClaims.ROLE),
				requiredClaim(jwt, AccessTokenClaims.STATUS),
				jwt.getClaimAsString(AccessTokenClaims.SESSION_ID)
		);
	}

	private Jwt decode(String token) {
		if (token == null || token.isBlank()) {
			throw new InvalidAccessTokenException("Access token is required");
		}
		try {
			return decoder.decode(token);
		} catch (JwtException exception) {
			throw new InvalidAccessTokenException("Invalid token", exception);
		}
	}

	private static long userId(Jwt jwt) {
		try {
			return Long.parseLong(jwt.getSubject());
		} catch (NumberFormatException exception) {
			throw new InvalidAccessTokenException("Invalid token subject", exception);
		}
	}

	private static String requiredClaim(Jwt jwt, String name) {
		String value = jwt.getClaimAsString(name);
		if (value == null || value.isBlank()) {
			throw new InvalidAccessTokenException("Missing token claim: " + name);
		}
		return value;
	}

	private static String requireText(String value, String name) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("JWT " + name + " is required");
		}
		return value;
	}
}
