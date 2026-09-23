package com.ssafy.aicc.identity.token;

import org.springframework.security.oauth2.jose.jws.JwsAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtEncoder;

/**
 * Access Token 을 서명하는 방법. Refresh Token 은 이것과 무관하게 늘 HS256 이다.
 *
 * @param keyId ES256 이면 헤더의 {@code kid}. 검증 쪽이 이것으로 공개키를 고른다. HS256 이면 null
 */
public record AccessTokenSigning(JwtEncoder encoder, JwsAlgorithm algorithm, String keyId) {

	JwsHeader header() {
		JwsHeader.Builder header = JwsHeader.with(algorithm);
		if (keyId != null) {
			header.keyId(keyId);
		}
		return header.build();
	}
}
