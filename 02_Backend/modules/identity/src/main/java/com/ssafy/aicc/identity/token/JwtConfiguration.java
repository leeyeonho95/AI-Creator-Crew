package com.ssafy.aicc.identity.token;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;

import com.ssafy.aicc.common.security.AccessTokenDecoders;
import com.ssafy.aicc.common.security.AccessTokenVerifier;
import com.ssafy.aicc.common.security.EcPemKeys;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({JwtProperties.class, AccessTokenKeyProperties.class})
public class JwtConfiguration {

	private static final int HMAC_KEY_BYTES = 32;

	@Bean
	Clock jwtClock() {
		return Clock.systemUTC();
	}

	@Bean
	SecretKey jwtSecretKey(JwtProperties properties, Environment environment) {
		String configured = properties.secretBase64();
		if (configured == null || configured.isBlank()) {
			if (environment.acceptsProfiles(Profiles.of("prod"))) {
				throw new IllegalStateException("JWT_SECRET_BASE64 is required in prod");
			}
			byte[] generated = new byte[HMAC_KEY_BYTES];
			new SecureRandom().nextBytes(generated);
			return new SecretKeySpec(generated, "HmacSHA256");
		}

		byte[] decoded = Base64.getDecoder().decode(configured);
		if (decoded.length < HMAC_KEY_BYTES) {
			throw new IllegalStateException("JWT_SECRET_BASE64 must decode to at least 32 bytes");
		}
		return new SecretKeySpec(decoded, "HmacSHA256");
	}

	/** Refresh Token 과 전환기 HS256 Access Token 을 서명한다. Identity 밖으로 나가지 않는 키다 */
	@Bean
	JwtEncoder jwtEncoder(SecretKey jwtSecretKey) {
		return NimbusJwtEncoder.withSecretKey(jwtSecretKey)
				.algorithm(MacAlgorithm.HS256)
				.build();
	}

	/** Refresh Token 과 전환기 HS256 Access Token 을 검증한다. ES256 토큰은 받지 않는다 */
	@Bean
	JwtDecoder jwtDecoder(SecretKey jwtSecretKey) {
		return NimbusJwtDecoder.withSecretKey(jwtSecretKey)
				.macAlgorithm(MacAlgorithm.HS256)
				.build();
	}

	/**
	 * ES256 키. 설정이 서로 모순되면 여기서 기동을 멈춘다 — 조용히 떴다가 401 루프를 만드는 것보다 낫다.
	 */
	@Bean
	AccessTokenKeyMaterial accessTokenKeyMaterial(AccessTokenKeyProperties properties) {
		ECKey current = null;
		if (properties.hasPrivateKey()) {
			current = EcPemKeys.keyPair(properties.privateKey(), properties.publicKey(), properties.keyId());
		} else if (properties.hasCurrentKey()) {
			current = EcPemKeys.publicKey(properties.publicKey(), properties.keyId());
		}
		List<ECKey> publicKeys = new ArrayList<>();
		if (current != null) {
			publicKeys.add(current.toPublicJWK());
		}
		if (properties.hasPreviousKey()) {
			publicKeys.add(EcPemKeys.publicKey(properties.previousPublicKey(), properties.previousKeyId()));
		}

		if (properties.signsWithEs256() && (current == null || !current.isPrivate())) {
			throw new IllegalStateException(
					"JWT_ACCESS_SIGNING_ALGORITHM=ES256 needs JWT_ACCESS_PRIVATE_KEY, JWT_ACCESS_PUBLIC_KEY and JWT_ACCESS_KEY_ID");
		}
		if (!properties.signsWithEs256() && !properties.acceptsLegacyHs256()) {
			throw new IllegalStateException(
					"JWT_ACCESS_ACCEPT_LEGACY_HS256=false while still signing HS256 would reject every issued token");
		}
		if (!properties.acceptsLegacyHs256() && publicKeys.isEmpty()) {
			throw new IllegalStateException(
					"JWT_ACCESS_ACCEPT_LEGACY_HS256=false needs at least one ES256 public key");
		}
		return new AccessTokenKeyMaterial(current, List.copyOf(publicKeys));
	}

	@Bean
	AccessTokenSigning accessTokenSigning(
			AccessTokenKeyProperties properties,
			AccessTokenKeyMaterial keys,
			JwtEncoder jwtEncoder
	) {
		if (!properties.signsWithEs256()) {
			return new AccessTokenSigning(jwtEncoder, MacAlgorithm.HS256, null);
		}
		JwtEncoder es256 = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(keys.current())));
		return new AccessTokenSigning(es256, SignatureAlgorithm.ES256, keys.current().getKeyID());
	}

	/** 요청 인증 필터가 쓴다. 발급자·대상은 발급 설정과 같은 값이어야 한다 */
	@Bean
	AccessTokenVerifier accessTokenVerifier(
			JwtDecoder jwtDecoder,
			JwtProperties properties,
			AccessTokenKeyProperties keyProperties,
			AccessTokenKeyMaterial keys
	) {
		JwtDecoder decoder = AccessTokenDecoders.create(
				keys.publicKeys(), keyProperties.acceptsLegacyHs256() ? jwtDecoder : null);
		return new AccessTokenVerifier(decoder, properties.issuer(), properties.audience());
	}

	@Bean
	TokenSubjectFactory tokenSubjectFactory() {
		return new TokenSubjectFactory();
	}

	/**
	 * @param current    지금 서명하는 키. 발급하지 않는 쪽이면 공개키만 있다. 설정이 없으면 null
	 * @param publicKeys 검증에 쓸 ES256 공개키. 현재 키와 교체 중인 옛 키
	 */
	record AccessTokenKeyMaterial(ECKey current, List<ECKey> publicKeys) {
	}
}
