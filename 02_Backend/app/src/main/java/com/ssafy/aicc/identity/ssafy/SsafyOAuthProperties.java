package com.ssafy.aicc.identity.ssafy;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("aicc.auth.ssafy")
public record SsafyOAuthProperties(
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
		return present(clientId) && present(clientSecret) && present(redirectUri);
	}

	private static boolean present(String value) {
		return value != null && !value.isBlank();
	}
}
