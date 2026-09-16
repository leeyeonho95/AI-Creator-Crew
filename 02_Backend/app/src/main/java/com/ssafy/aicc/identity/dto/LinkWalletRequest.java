package com.ssafy.aicc.identity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record LinkWalletRequest(
		@NotBlank
		@Pattern(regexp = "^0x[0-9a-fA-F]{40}$")
		String walletAddress
) {
}
