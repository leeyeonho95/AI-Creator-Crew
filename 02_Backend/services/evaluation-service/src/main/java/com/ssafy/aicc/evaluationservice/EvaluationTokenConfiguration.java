package com.ssafy.aicc.evaluationservice;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import com.nimbusds.jose.jwk.ECKey;
import com.ssafy.aicc.common.security.AccessTokenDecoders;
import com.ssafy.aicc.common.security.AccessTokenVerifier;
import com.ssafy.aicc.common.security.EcPemKeys;

/**
 * Access Token 검증(발급은 Identity 만 한다). 설정 이름·규칙은 app·identity-service 와 같다 — 같은 .env 로
 * 세 실행 파일이 같은 토큰을 받아야 한다({@code features/identity/msa-identity-service.md} §5).
 *
 * <p>ES256 공개키가 있으면 그것으로, 전환기 HS256 을 받는 동안({@code JWT_ACCESS_ACCEPT_LEGACY_HS256=true})은
 * 공유 대칭키로도 검증한다. 둘 다 없으면 기동하지 않는다 — 모든 로그인 요청이 조용히 401 이 되는 것보다 낫다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EvaluationTokenConfiguration.JwtSettings.class)
class EvaluationTokenConfiguration {

	private static final int HMAC_KEY_BYTES = 32;

	/** Evaluation 모듈이 쓴다(세션 만료·투표 시각·보상 재전송). app 에서는 Identity 가 이 빈을 준다 */
	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

	@Bean
	AccessTokenVerifier accessTokenVerifier(JwtSettings settings) {
		List<ECKey> publicKeys = new ArrayList<>();
		JwtSettings.Access access = settings.access();
		if (present(access.publicKey())) {
			publicKeys.add(EcPemKeys.publicKey(access.publicKey(), access.keyId()));
		}
		if (present(access.previousPublicKey())) {
			publicKeys.add(EcPemKeys.publicKey(access.previousPublicKey(), access.previousKeyId()));
		}
		JwtDecoder legacy = null;
		if (access.acceptLegacyHs256()) {
			if (!present(settings.secretBase64())) {
				throw new IllegalStateException("JWT_SECRET_BASE64 is required while JWT_ACCESS_ACCEPT_LEGACY_HS256=true");
			}
			byte[] decoded = Base64.getDecoder().decode(settings.secretBase64());
			if (decoded.length < HMAC_KEY_BYTES) {
				throw new IllegalStateException("JWT_SECRET_BASE64 must decode to at least 32 bytes");
			}
			SecretKey key = new SecretKeySpec(decoded, "HmacSHA256");
			legacy = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
		} else if (publicKeys.isEmpty()) {
			throw new IllegalStateException("JWT_ACCESS_ACCEPT_LEGACY_HS256=false needs JWT_ACCESS_PUBLIC_KEY");
		}
		return new AccessTokenVerifier(AccessTokenDecoders.create(publicKeys, legacy), settings.issuer(),
				settings.audience());
	}

	private static boolean present(String value) {
		return value != null && !value.isBlank();
	}

	@ConfigurationProperties("aicc.security.jwt")
	record JwtSettings(String issuer, String audience, String secretBase64, Access access) {

		JwtSettings {
			access = access == null ? new Access(true, null, null, null, null) : access;
		}

		record Access(boolean acceptLegacyHs256, String keyId, String publicKey, String previousKeyId,
				String previousPublicKey) {
		}
	}
}
