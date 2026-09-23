package com.ssafy.aicc.common.security;

import java.text.ParseException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;

/**
 * Access Token 디코더. 헤더의 {@code alg} 를 보고 ES256 과 전환기의 HS256 중 하나로 검증한다.
 *
 * <p>ES256 → HS256 전환은 이 디코더가 두 형식을 함께 받는 기간을 거친다
 * ({@code features/identity/msa-identity-service.md} §5.2). 발급 쪽이 ES256 으로 바꾼 뒤에도
 * 남아 있던 HS256 Access Token(최대 15분)이 통과해야 사용자가 로그아웃되지 않는다.
 * 전환이 끝나면 {@code legacyHs256} 없이 만든다.
 *
 * <p>ES256 키는 {@code kid} 로 고른다. 키를 교체할 때는 새 키와 옛 키의 공개키를 함께 넘긴다.
 */
public final class AccessTokenDecoders {

	private AccessTokenDecoders() {
	}

	/**
	 * @param es256PublicKeys 검증에 쓸 ES256 공개키. 비어 있으면 ES256 토큰을 받지 않는다
	 * @param legacyHs256     전환기의 HS256 디코더. null 이면 HS256 토큰을 받지 않는다
	 */
	public static JwtDecoder create(List<ECKey> es256PublicKeys, JwtDecoder legacyHs256) {
		JwtDecoder es256 = es256PublicKeys == null || es256PublicKeys.isEmpty() ? null : es256(es256PublicKeys);
		if (es256 == null && legacyHs256 == null) {
			throw new IllegalArgumentException("Access token decoder needs ES256 public keys or legacy HS256");
		}
		return token -> route(token, es256, legacyHs256).decode(token);
	}

	private static JwtDecoder es256(List<ECKey> publicKeys) {
		List<JWK> keys = new ArrayList<>();
		for (ECKey key : publicKeys) {
			// 개인키가 섞여 들어와도 검증 쪽에는 공개 부분만 둔다
			keys.add(key.toPublicJWK());
		}
		return NimbusJwtDecoder.withJwkSource(new ImmutableJWKSet<>(new JWKSet(keys)))
				.jwsAlgorithm(SignatureAlgorithm.ES256)
				.build();
	}

	private static JwtDecoder route(String token, JwtDecoder es256, JwtDecoder legacyHs256) {
		JWSAlgorithm algorithm;
		try {
			algorithm = JWSObject.parse(token).getHeader().getAlgorithm();
		} catch (ParseException | RuntimeException exception) {
			throw new BadJwtException("Malformed access token", exception);
		}
		if (JWSAlgorithm.ES256.equals(algorithm) && es256 != null) {
			return es256;
		}
		if (JWSAlgorithm.HS256.equals(algorithm) && legacyHs256 != null) {
			return legacyHs256;
		}
		throw new BadJwtException("Unsupported access token algorithm: " + algorithm);
	}
}
