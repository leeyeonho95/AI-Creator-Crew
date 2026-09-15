package com.ssafy.aicc.identity.google;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("aicc.auth.google")
public record GoogleOAuthProperties(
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
		return present(clientId) && present(clientSecret) && present(redirectUri)
				&& present(loginSuccessUri) && present(loginFailureUri);
	}

	private static boolean present(String value) {
		return value != null && !value.isBlank();
	}
}
