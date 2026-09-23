package com.ssafy.aicc.identity.token;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Access Token 서명 방식과 키. 아무것도 넣지 않으면 기존처럼 HS256 으로 발급·검증한다.
 *
 * <p>ES256 전환은 설정만으로 세 단계를 거친다({@code features/identity/msa-identity-service.md} §5.2).
 * <ol>
 *   <li>키를 넣는다 — 검증기가 ES256 도 받는다. 발급은 아직 HS256</li>
 *   <li>{@code signingAlgorithm=ES256} — 발급을 바꾼다. 남은 HS256 토큰도 계속 받는다</li>
 *   <li>15분(Access TTL) 뒤 {@code acceptLegacyHs256=false} — HS256 Access Token 을 더 받지 않는다</li>
 * </ol>
 *
 * @param signingAlgorithm   {@code HS256}(기본) 또는 {@code ES256}
 * @param acceptLegacyHs256  HS256 Access Token 을 받는가. 기본 true
 * @param privateKey         ES256 개인키(PKCS#8 PEM). 발급하는 쪽만 가진다
 * @param previousPublicKey  키 교체 중인 옛 공개키. 교체 전 토큰이 만료될 때까지 둔다
 */
@ConfigurationProperties("aicc.security.jwt.access")
public record AccessTokenKeyProperties(
		String signingAlgorithm,
		Boolean acceptLegacyHs256,
		String keyId,
		String privateKey,
		String publicKey,
		String previousKeyId,
		String previousPublicKey
) {

	public boolean signsWithEs256() {
		String algorithm = signingAlgorithm == null || signingAlgorithm.isBlank() ? "HS256" : signingAlgorithm.trim();
		return switch (algorithm) {
			case "HS256" -> false;
			case "ES256" -> true;
			default -> throw new IllegalArgumentException(
					"JWT_ACCESS_SIGNING_ALGORITHM must be HS256 or ES256: " + signingAlgorithm);
		};
	}

	public boolean acceptsLegacyHs256() {
		return acceptLegacyHs256 == null || acceptLegacyHs256;
	}

	boolean hasCurrentKey() {
		return publicKey != null && !publicKey.isBlank();
	}

	boolean hasPrivateKey() {
		return privateKey != null && !privateKey.isBlank();
	}

	boolean hasPreviousKey() {
		return previousPublicKey != null && !previousPublicKey.isBlank();
	}
}
