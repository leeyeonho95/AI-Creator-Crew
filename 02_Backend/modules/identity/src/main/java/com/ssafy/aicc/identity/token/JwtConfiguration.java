package com.ssafy.aicc.identity.token;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.ssafy.aicc.common.security.AccessTokenVerifier;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(JwtProperties.class)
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

	@Bean
	JwtEncoder jwtEncoder(SecretKey jwtSecretKey) {
		return NimbusJwtEncoder.withSecretKey(jwtSecretKey)
				.algorithm(MacAlgorithm.HS256)
				.build();
	}

	@Bean
	JwtDecoder jwtDecoder(SecretKey jwtSecretKey) {
		return NimbusJwtDecoder.withSecretKey(jwtSecretKey)
				.macAlgorithm(MacAlgorithm.HS256)
				.build();
	}

	/** 요청 인증 필터가 쓴다. 발급자·대상은 발급 설정과 같은 값이어야 한다 */
	@Bean
	AccessTokenVerifier accessTokenVerifier(JwtDecoder jwtDecoder, JwtProperties properties) {
		return new AccessTokenVerifier(jwtDecoder, properties.issuer(), properties.audience());
	}

	@Bean
	TokenSubjectFactory tokenSubjectFactory() {
		return new TokenSubjectFactory();
	}
}
