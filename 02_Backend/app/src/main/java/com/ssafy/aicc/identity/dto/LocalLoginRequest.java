package com.ssafy.aicc.identity.dto;

import jakarta.validation.constraints.NotBlank;

public record LocalLoginRequest(
		@NotBlank String key,
		boolean rememberMe
) {
}
