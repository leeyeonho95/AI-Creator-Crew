package com.ssafy.aicc.identity.token;

import static com.ssafy.aicc.common.security.AccessTokenClaims.ACCESS;
import static com.ssafy.aicc.common.security.AccessTokenClaims.ROLE;
import static com.ssafy.aicc.common.security.AccessTokenClaims.SESSION_ID;
import static com.ssafy.aicc.common.security.AccessTokenClaims.STATUS;
import static com.ssafy.aicc.common.security.AccessTokenClaims.TOKEN_TYPE;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.common.security.AccessTokenVerifier;
import com.ssafy.aicc.common.security.InvalidAccessTokenException;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;

@Service
public class JwtAuthTokenService {

	// Access Token 클레임 이름은 검증하는 서비스와 공유하는 AccessTokenClaims 에 있다.
	// 아래 둘은 Refresh Token 에만 쓰고 Identity 밖으로 나가지 않는다.
	private static final String REFRESH = "refresh";
	private static final String REMEMBER_ME = "remember_me";

	private final JwtEncoder encoder;
	private final JwtDecoder decoder;
	private final JwtProperties properties;
	private final RefreshSessionStore refreshSessionStore;
	private final Clock clock;
	private final AccessTokenVerifier accessTokenVerifier;
	private final TokenSubjectFactory subjects = new TokenSubjectFactory();

	public JwtAuthTokenService(
			JwtEncoder encoder,
			JwtDecoder decoder,
			JwtProperties properties,
			RefreshSessionStore refreshSessionStore,
			Clock clock
	) {
		this.encoder = encoder;
		this.decoder = decoder;
		this.properties = properties;
		this.refreshSessionStore = refreshSessionStore;
		this.clock = clock;
		this.accessTokenVerifier = new AccessTokenVerifier(decoder, properties.issuer(), properties.audience());
	}

	public IssuedTokenPair issue(TokenSubject subject, boolean rememberMe) {
		requireActive(subject);
		String sessionId = UUID.randomUUID().toString();
		String refreshTokenId = UUID.randomUUID().toString();
		Duration refreshTtl = rememberMe
				? properties.rememberMeRefreshTokenTtl()
				: properties.refreshTokenTtl();
		IssuedTokenPair pair = createPair(subject, sessionId, refreshTokenId, refreshTtl, rememberMe);
		refreshSessionStore.save(new RefreshSession(sessionId, subject.userId(), refreshTokenId), refreshTtl);
		return pair;
	}

	public IssuedTokenPair rotate(String refreshToken) {
		Jwt jwt = decode(refreshToken, REFRESH);
		TokenSubject subject = subject(jwt);
		requireActive(subject);
		String sessionId = requiredClaim(jwt, SESSION_ID);
		String currentTokenId = jwt.getId();
		String nextTokenId = UUID.randomUUID().toString();
		boolean rememberMe = Boolean.TRUE.equals(jwt.getClaimAsBoolean(REMEMBER_ME));
		Duration refreshTtl = rememberMe
				? properties.rememberMeRefreshTokenTtl()
				: properties.refreshTokenTtl();
		IssuedTokenPair next = createPair(subject, sessionId, nextTokenId, refreshTtl, rememberMe);
		boolean rotated = refreshSessionStore.rotate(
				new RefreshSession(sessionId, subject.userId(), currentTokenId),
				nextTokenId,
				refreshTtl
		);
		if (!rotated) {
			throw new InvalidAuthTokenException("Refresh token is expired, revoked, or already used");
		}
		return next;
	}

	/**
	 * 요청 인증 필터와 같은 검증 경로를 탄다({@link AccessTokenVerifier} + {@link TokenSubjectFactory}).
	 * Access Token 검증 규칙이 두 벌로 갈라지지 않게 하려는 것이다.
	 */
	public TokenSubject parseAccessToken(String accessToken) {
		try {
			return subjects.create(accessTokenVerifier.verify(accessToken));
		} catch (InvalidAccessTokenException exception) {
			throw new InvalidAuthTokenException(exception.getMessage(), exception);
		}
	}

	public void revoke(String refreshToken) {
		Jwt jwt = decode(refreshToken, REFRESH);
		refreshSessionStore.revoke(requiredClaim(jwt, SESSION_ID));
	}

	private IssuedTokenPair createPair(
			TokenSubject subject,
			String sessionId,
			String refreshTokenId,
			Duration refreshTtl,
			boolean rememberMe
	) {
		Instant issuedAt = clock.instant();
		Instant accessExpiresAt = issuedAt.plus(properties.accessTokenTtl());
		Instant refreshExpiresAt = issuedAt.plus(refreshTtl);
		String accessToken = encode(
				subject, ACCESS, UUID.randomUUID().toString(), sessionId, issuedAt, accessExpiresAt, rememberMe);
		String refreshToken = encode(
				subject, REFRESH, refreshTokenId, sessionId, issuedAt, refreshExpiresAt, rememberMe);
		return new IssuedTokenPair(accessToken, accessExpiresAt, refreshToken, refreshExpiresAt, sessionId);
	}

	private String encode(
			TokenSubject subject,
			String tokenType,
			String tokenId,
			String sessionId,
			Instant issuedAt,
			Instant expiresAt,
			boolean rememberMe
	) {
		JwtClaimsSet claims = JwtClaimsSet.builder()
				.issuer(properties.issuer())
				.audience(List.of(properties.audience()))
				.subject(subject.userId().toString())
				.issuedAt(issuedAt)
				.expiresAt(expiresAt)
				.id(tokenId)
				.claim(TOKEN_TYPE, tokenType)
				.claim(SESSION_ID, sessionId)
				.claim(ROLE, subject.role().name())
				.claim(STATUS, subject.status().name())
				.claim(REMEMBER_ME, rememberMe)
				.build();
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

	private Jwt decode(String token, String expectedType) {
		try {
			Jwt jwt = decoder.decode(token);
			if (!properties.issuer().equals(jwt.getClaimAsString("iss"))
					|| !jwt.getAudience().contains(properties.audience())
					|| !expectedType.equals(jwt.getClaimAsString(TOKEN_TYPE))) {
				throw new InvalidAuthTokenException("Invalid token claims");
			}
			return jwt;
		} catch (JwtException | NullPointerException exception) {
			throw new InvalidAuthTokenException("Invalid token", exception);
		}
	}

	private TokenSubject subject(Jwt jwt) {
		try {
			return new TokenSubject(
					Long.valueOf(jwt.getSubject()),
					UserRole.valueOf(requiredClaim(jwt, ROLE)),
					UserStatus.valueOf(requiredClaim(jwt, STATUS))
			);
		} catch (IllegalArgumentException exception) {
			throw new InvalidAuthTokenException("Invalid token subject", exception);
		}
	}

	private String requiredClaim(Jwt jwt, String name) {
		String value = jwt.getClaimAsString(name);
		if (value == null || value.isBlank()) {
			throw new InvalidAuthTokenException("Missing token claim: " + name);
		}
		return value;
	}

	private void requireActive(TokenSubject subject) {
		if (subject.status() != UserStatus.ACTIVE) {
			throw new InvalidAuthTokenException("Inactive users cannot receive tokens");
		}
	}
}
