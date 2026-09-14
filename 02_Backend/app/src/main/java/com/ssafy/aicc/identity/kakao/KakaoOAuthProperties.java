package com.ssafy.aicc.identity.kakao;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("aicc.auth.kakao")
public record KakaoOAuthProperties(
		String clientId,
		String clientSecret,
		String redirectUri,
		String loginSuccessUri,
		String loginFailureUri,
		String authorizationUri,
		String tokenUri,
		String userInfoUri
) {
	public boolean configured() {
		return present(clientId) && present(redirectUri)
				&& present(loginSuccessUri) && present(loginFailureUri);
	}

	private static boolean present(String value) {
		return value != null && !value.isBlank();
	}
}
