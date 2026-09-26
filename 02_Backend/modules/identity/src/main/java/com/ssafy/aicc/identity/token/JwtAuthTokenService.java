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

import org.springframework.beans.factory.annotation.Autowired;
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

	/** Refresh Token 전용. HS256 이고 Identity 밖으로 나가지 않는다 */
	private final JwtEncoder encoder;
	private final JwtDecoder decoder;
	private final JwtProperties properties;
	private final RefreshSessionStore refreshSessionStore;
	private final Clock clock;
	/** Access Token 서명. 설정에 따라 HS256 또는 ES256 이다(§5.2) */
	private final AccessTokenSigning accessSigning;
	private final AccessTokenVerifier accessTokenVerifier;
	private final TokenSubjectFactory subjects = new TokenSubjectFactory();

	/** Access·Refresh 를 모두 같은 HS256 키로 다룬다. ES256 설정이 없던 때와 같다 */
	public JwtAuthTokenService(
			JwtEncoder encoder,
			JwtDecoder decoder,
			JwtProperties properties,
			RefreshSessionStore refreshSessionStore,
			Clock clock
	) {
		this(encoder, decoder, properties, refreshSessionStore, clock,
				new AccessTokenSigning(encoder, MacAlgorithm.HS256, null),
				new AccessTokenVerifier(decoder, properties.issuer(), properties.audience()));
	}

	@Autowired
	public JwtAuthTokenService(
			JwtEncoder encoder,
			JwtDecoder decoder,
			JwtProperties properties,
			RefreshSessionStore refreshSessionStore,
			Clock clock,
			AccessTokenSigning accessSigning,
			AccessTokenVerifier accessTokenVerifier
	) {
		this.encoder = encoder;
		this.decoder = decoder;
		this.properties = properties;
		this.refreshSessionStore = refreshSessionStore;
		this.clock = clock;
		this.accessSigning = accessSigning;
		this.accessTokenVerifier = accessTokenVerifier;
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

	/**
	 * Refresh Token 을 검증만 하고 주인의 사용자 번호를 돌려준다. 세션을 회전하지 않는다.
	 *
	 * <p>회전 전에 DB 의 현재 계정 상태를 확인하려는 쪽이 쓴다({@code TokenRefreshService}).
	 */
	public long refreshTokenOwner(String refreshToken) {
		return subject(decode(refreshToken, REFRESH)).userId();
	}

	/**
	 * 토큰 안의 클레임으로 새 토큰을 만든다. DB 상태를 보지 않는다.
	 *
	 * <p>요청 처리에는 {@link #rotate(String, TokenSubject)} 를 쓴다. 이 메서드만 쓰면 정지된 사용자가
	 * 옛 클레임(ACTIVE)으로 갱신을 계속할 수 있다.
	 */
	public IssuedTokenPair rotate(String refreshToken) {
		Jwt jwt = decode(refreshToken, REFRESH);
		return rotate(jwt, subject(jwt));
	}

	/**
	 * DB 에서 다시 읽은 현재 사용자로 새 토큰을 만든다. 역할·상태가 바뀌었으면 새 토큰에 반영된다.
	 *
	 * @param current 이 Refresh Token 주인의 현재 상태. 주인이 아니면 거절한다
	 */
	public IssuedTokenPair rotate(String refreshToken, TokenSubject current) {
		Jwt jwt = decode(refreshToken, REFRESH);
		if (!subject(jwt).userId().equals(current.userId())) {
			throw new InvalidAuthTokenException("Refresh token owner mismatch");
		}
		return rotate(jwt, current);
	}

	private IssuedTokenPair rotate(Jwt jwt, TokenSubject subject) {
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
		if (ACCESS.equals(tokenType)) {
			return accessSigning.encoder()
					.encode(JwtEncoderParameters.from(accessSigning.header(), claims))
					.getTokenValue();
		}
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
