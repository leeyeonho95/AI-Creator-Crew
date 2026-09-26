package com.ssafy.aicc.identity.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.identity.application.AuthenticatedExternalIdentity;
import com.ssafy.aicc.identity.application.ExternalLoginResult;
import com.ssafy.aicc.identity.application.ExternalLoginService;
import com.ssafy.aicc.identity.domain.AuthProvider;
import com.ssafy.aicc.identity.token.InvalidAuthTokenException;

/**
 * local 프로필 전용 개발 로그인. app 과 identity-service 가 같은 코드를 싣는다 — MSA 스택에서는 Gateway 가
 * {@code /api/auth/local/**} 를 identity-service 로 보낸다(app 의 전용 계정은 {@code identity} schema 를 볼 수 없다).
 */
@Profile("local")
@Service
@EnableConfigurationProperties(LocalAuthProperties.class)
public class LocalAuthenticationService {

	private final LocalAuthProperties properties;
	private final ExternalLoginService loginService;

	public LocalAuthenticationService(LocalAuthProperties properties, ExternalLoginService loginService) {
		this.properties = properties;
		this.loginService = loginService;
	}

	public ExternalLoginResult login(String key, boolean rememberMe) {
		if (!matchesConfiguredKey(key)) {
			throw new InvalidAuthTokenException("Invalid local authentication key");
		}
		AuthenticatedExternalIdentity identity = new AuthenticatedExternalIdentity(
				AuthProvider.LOCAL,
				properties.providerUserId(),
				properties.email()
		);
		return loginService.login(identity, properties.nickname(), rememberMe);
	}

	private boolean matchesConfiguredKey(String candidate) {
		String configured = properties.key();
		if (configured == null || configured.isBlank() || candidate == null) {
			return false;
		}
		return MessageDigest.isEqual(
				configured.getBytes(StandardCharsets.UTF_8),
				candidate.getBytes(StandardCharsets.UTF_8)
		);
	}
}
