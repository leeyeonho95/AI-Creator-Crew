package com.ssafy.aicc.identity.application;

import com.ssafy.aicc.identity.token.IssuedTokenPair;

public record ExternalLoginResult(
		IdentityProvisioningResult identity,
		IssuedTokenPair tokens
) {
}
