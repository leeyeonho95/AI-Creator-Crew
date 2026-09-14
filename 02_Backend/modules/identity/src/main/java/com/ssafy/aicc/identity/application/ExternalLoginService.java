package com.ssafy.aicc.identity.application;

import org.springframework.stereotype.Service;

import com.ssafy.aicc.identity.token.IssuedTokenPair;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.token.TokenSubject;

@Service
public class ExternalLoginService {

	private final IdentityProvisioningService provisioningService;
	private final JwtAuthTokenService tokenService;

	public ExternalLoginService(
			IdentityProvisioningService provisioningService,
			JwtAuthTokenService tokenService
	) {
		this.provisioningService = provisioningService;
		this.tokenService = tokenService;
	}

	public ExternalLoginResult login(
			AuthenticatedExternalIdentity externalIdentity,
			String initialNickname,
			boolean rememberMe
	) {
		IdentityProvisioningResult identity = provisioningService.findOrCreate(
				externalIdentity,
				initialNickname
		);
		IssuedTokenPair tokens = tokenService.issue(
				new TokenSubject(identity.userId(), identity.role(), identity.status()),
				rememberMe
		);
		return new ExternalLoginResult(identity, tokens);
	}
}
