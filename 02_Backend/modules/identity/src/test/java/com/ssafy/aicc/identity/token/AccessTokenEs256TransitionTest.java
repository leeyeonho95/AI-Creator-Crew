package com.ssafy.aicc.identity.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.nimbusds.jwt.SignedJWT;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;

/**
 * Access Token ES256 전환 3단계와 키 설정 규칙(features/identity/msa-identity-service.md §5.2·§5.3).
 *
 * <p>순서가 깨지면 한 실행 파일이 다른 실행 파일의 토큰을 거절해 사용자 전원이 401 루프에 빠진다.
 * 특히 1단계 검증기가 2단계 발급 토큰을 받는지, 3단계가 HS256 을 거절하는지를 지킨다.
 */
class AccessTokenEs256TransitionTest {

	// 디코더는 만료를 실제 현재 시각으로 본다. 발급 시각도 현재로 맞춘다
	private static final Instant NOW = Instant.now();
	private static final TokenSubject USER = new TokenSubject(7L, UserRole.USER, UserStatus.ACTIVE);

	private final SecretKey hmac = new SecretKeySpec(new byte[32], "HmacSHA256");
	private final JwtEncoder hsEncoder = NimbusJwtEncoder.withSecretKey(hmac).algorithm(MacAlgorithm.HS256).build();
	private final JwtDecoder hsDecoder = NimbusJwtDecoder.withSecretKey(hmac).macAlgorithm(MacAlgorithm.HS256).build();
	private final JwtProperties jwt = new JwtProperties("aicc-backend", "aicc-api",
			Duration.ofMinutes(15), Duration.ofDays(1), Duration.ofDays(14), null);
	private final String[] keyA = pemPair();
	private final String[] keyB = pemPair();

	private static String[] pemPair() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
			generator.initialize(new ECGenParameterSpec("secp256r1"));
			KeyPair pair = generator.generateKeyPair();
			Base64.Encoder b64 = Base64.getMimeEncoder(64, "\n".getBytes());
			return new String[] {
					"-----BEGIN PRIVATE KEY-----\n" + b64.encodeToString(pair.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----",
					"-----BEGIN PUBLIC KEY-----\n" + b64.encodeToString(pair.getPublic().getEncoded()) + "\n-----END PUBLIC KEY-----"
			};
		} catch (Exception exception) {
			throw new IllegalStateException(exception);
		}
	}

	private JwtAuthTokenService service(AccessTokenKeyProperties keys) {
		JwtConfiguration config = new JwtConfiguration();
		JwtConfiguration.AccessTokenKeyMaterial material = config.accessTokenKeyMaterial(keys);
		return new JwtAuthTokenService(hsEncoder, hsDecoder, jwt, new MemoryStore(), Clock.fixed(NOW, ZoneOffset.UTC),
				config.accessTokenSigning(keys, material, hsEncoder),
				config.accessTokenVerifier(hsDecoder, jwt, keys, material));
	}

	private static AccessTokenKeyProperties props(String algorithm, Boolean legacy, String kid, String priv, String pub,
			String prevKid, String prevPub) {
		return new AccessTokenKeyProperties(algorithm, legacy, kid, priv, pub, prevKid, prevPub);
	}

	private static String alg(String token) throws Exception {
		return SignedJWT.parse(token).getHeader().getAlgorithm().getName();
	}

	private static String kid(String token) throws Exception {
		return SignedJWT.parse(token).getHeader().getKeyID();
	}

	@Test
	void transitionSteps() throws Exception {
		JwtAuthTokenService step0 = service(props(null, null, null, null, null, null, null));
		JwtAuthTokenService step1 = service(props("HS256", true, "k1", keyA[0], keyA[1], null, null));
		JwtAuthTokenService step2 = service(props("ES256", true, "k1", keyA[0], keyA[1], null, null));
		JwtAuthTokenService step3 = service(props("ES256", false, "k1", keyA[0], keyA[1], null, null));

		String hsAccess = step0.issue(USER, false).accessToken();
		assertThat(alg(hsAccess)).isEqualTo("HS256");
		assertThat(alg(step1.issue(USER, false).accessToken())).isEqualTo("HS256");

		IssuedTokenPair es = step2.issue(USER, false);
		assertThat(alg(es.accessToken())).isEqualTo("ES256");
		assertThat(kid(es.accessToken())).isEqualTo("k1");
		assertThat(alg(es.refreshToken())).as("Refresh 는 늘 HS256").isEqualTo("HS256");

		// 1단계 검증기는 2단계가 발급한 ES256 도 받는다 — 발급을 바꾸기 전에 검증기부터 준비된다
		assertThat(step1.parseAccessToken(es.accessToken())).isEqualTo(USER);
		assertThat(step1.parseAccessToken(hsAccess)).isEqualTo(USER);
		// 2단계는 남아 있던 HS256 도 받는다 — 사용자가 로그아웃되지 않는다
		assertThat(step2.parseAccessToken(hsAccess)).isEqualTo(USER);
		assertThat(step2.parseAccessToken(es.accessToken())).isEqualTo(USER);
		// 3단계는 HS256 Access Token 을 거절한다
		assertThatThrownBy(() -> step3.parseAccessToken(hsAccess)).isInstanceOf(InvalidAuthTokenException.class);
		assertThat(step3.parseAccessToken(es.accessToken())).isEqualTo(USER);
		// 0단계(키 없음)는 ES256 을 모른다
		assertThatThrownBy(() -> step0.parseAccessToken(es.accessToken())).isInstanceOf(InvalidAuthTokenException.class);

		// ES256 모드에서도 Refresh 회전이 된다. 회전 결과 Access 도 ES256 이다
		IssuedTokenPair rotated = step2.rotate(es.refreshToken());
		assertThat(alg(rotated.accessToken())).isEqualTo("ES256");
	}

	@Test
	void es256AccessTokenIsNotAcceptedAsRefreshToken() {
		JwtAuthTokenService es = service(props("ES256", true, "k1", keyA[0], keyA[1], null, null));
		IssuedTokenPair pair = es.issue(USER, false);
		assertThatThrownBy(() -> es.rotate(pair.accessToken())).isInstanceOf(InvalidAuthTokenException.class);
	}

	@Test
	void unknownKeyIsRejectedAndPreviousKeyIsAcceptedDuringRotation() {
		JwtAuthTokenService signedByB = service(props("ES256", true, "k2", keyB[0], keyB[1], null, null));
		JwtAuthTokenService onlyA = service(props("ES256", false, "k1", keyA[0], keyA[1], null, null));
		JwtAuthTokenService aWithPreviousB = service(props("ES256", false, "k1", keyA[0], keyA[1], "k2", keyB[1]));

		String tokenFromB = signedByB.issue(USER, false).accessToken();
		assertThatThrownBy(() -> onlyA.parseAccessToken(tokenFromB)).isInstanceOf(InvalidAuthTokenException.class);
		assertThat(aWithPreviousB.parseAccessToken(tokenFromB)).isEqualTo(USER);
	}

	@Test
	void contradictoryConfigurationStopsStartup() {
		JwtConfiguration config = new JwtConfiguration();
		assertThatThrownBy(() -> config.accessTokenKeyMaterial(props("ES256", true, "k1", null, keyA[1], null, null)))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> config.accessTokenKeyMaterial(props("HS256", false, "k1", keyA[0], keyA[1], null, null)))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> config.accessTokenKeyMaterial(props("ES256", true, "k1", keyA[0], keyB[1], null, null)))
				.as("짝이 안 맞는 키").isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> config.accessTokenKeyMaterial(props("RS256", true, null, null, null, null, null)))
				.isInstanceOf(IllegalArgumentException.class);
		// 본문 base64 한 줄만 넣어도 읽힌다
		String oneLinePrivate = keyA[0].replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
		String oneLinePublic = keyA[1].replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
		assertThat(config.accessTokenKeyMaterial(props("ES256", true, "k1", oneLinePrivate, oneLinePublic, null, null))
				.publicKeys()).hasSize(1);
	}

	private static final class MemoryStore implements RefreshSessionStore {
		private final Map<String, RefreshSession> sessions = new ConcurrentHashMap<>();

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
			RefreshSession current = sessions.get(expected.sessionId());
			if (current == null || !current.equals(expected)) {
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
