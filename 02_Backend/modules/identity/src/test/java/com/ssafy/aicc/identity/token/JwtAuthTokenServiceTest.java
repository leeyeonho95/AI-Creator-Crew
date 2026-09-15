package com.ssafy.aicc.identity.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;

class JwtAuthTokenServiceTest {

	private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
	private static final Duration ACCESS_TTL = Duration.ofMinutes(15);
	private static final Duration REFRESH_TTL = Duration.ofDays(1);
	private static final Duration REMEMBER_ME_TTL = Duration.ofDays(14);

	private InMemoryRefreshSessionStore sessionStore;
	private JwtAuthTokenService tokenService;

	@BeforeEach
	void setUp() {
		SecretKey key = new SecretKeySpec(new byte[32], "HmacSHA256");
		JwtEncoder encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
		JwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
		JwtProperties properties = new JwtProperties(
				"aicc-backend",
				"aicc-api",
				ACCESS_TTL,
				REFRESH_TTL,
				REMEMBER_ME_TTL,
				null
		);
		sessionStore = new InMemoryRefreshSessionStore();
		tokenService = new JwtAuthTokenService(
				encoder,
				decoder,
				properties,
				sessionStore,
				Clock.fixed(NOW, ZoneOffset.UTC)
		);
	}

	@Test
	void issuesAccessAndRememberMeRefreshTokens() {
		TokenSubject subject = activeUser();

		IssuedTokenPair pair = tokenService.issue(subject, true);

		assertThat(pair.accessExpiresAt()).isEqualTo(NOW.plus(ACCESS_TTL));
		assertThat(pair.refreshExpiresAt()).isEqualTo(NOW.plus(REMEMBER_ME_TTL));
		assertThat(tokenService.parseAccessToken(pair.accessToken())).isEqualTo(subject);
		assertThat(sessionStore.find(pair.refreshSessionId())).isPresent();
	}

	@Test
	void rotatesRefreshTokenOnlyOnce() {
		IssuedTokenPair issued = tokenService.issue(activeUser(), false);

		IssuedTokenPair rotated = tokenService.rotate(issued.refreshToken());

		assertThat(rotated.refreshSessionId()).isEqualTo(issued.refreshSessionId());
		assertThat(rotated.refreshToken()).isNotEqualTo(issued.refreshToken());
		assertThatThrownBy(() -> tokenService.rotate(issued.refreshToken()))
				.isInstanceOf(InvalidAuthTokenException.class);
	}

	@Test
	void preservesRememberMePolicyDuringRotation() {
		IssuedTokenPair issued = tokenService.issue(activeUser(), true);

		IssuedTokenPair rotated = tokenService.rotate(issued.refreshToken());

		assertThat(rotated.refreshExpiresAt()).isEqualTo(NOW.plus(REMEMBER_ME_TTL));
	}

	@Test
	void rejectsRefreshTokenWhenAccessTokenIsExpected() {
		IssuedTokenPair pair = tokenService.issue(activeUser(), false);

		assertThatThrownBy(() -> tokenService.parseAccessToken(pair.refreshToken()))
				.isInstanceOf(InvalidAuthTokenException.class);
	}

	@Test
	void rejectsTokenIssuanceForSuspendedUser() {
		TokenSubject suspended = new TokenSubject(1L, UserRole.USER, UserStatus.SUSPENDED);

		assertThatThrownBy(() -> tokenService.issue(suspended, false))
				.isInstanceOf(InvalidAuthTokenException.class);
	}

	private TokenSubject activeUser() {
		return new TokenSubject(1L, UserRole.USER, UserStatus.ACTIVE);
	}

	private static class InMemoryRefreshSessionStore implements RefreshSessionStore {

		private final Map<String, RefreshSession> sessions = new HashMap<>();

		@Override
		public void save(RefreshSession session, Duration ttl) {
			sessions.put(session.sessionId(), session);
		}

		@Override
		public Optional<RefreshSession> find(String sessionId) {
			return Optional.ofNullable(sessions.get(sessionId));
		}

		@Override
		public boolean rotate(RefreshSession expected, String newTokenId, Duration ttl) {
			if (!expected.equals(sessions.get(expected.sessionId()))) {
				return false;
			}
			sessions.put(expected.sessionId(), new RefreshSession(expected.sessionId(), expected.userId(), newTokenId));
			return true;
		}

		@Override
		public void revoke(String sessionId) {
			sessions.remove(sessionId);
		}
	}
}
