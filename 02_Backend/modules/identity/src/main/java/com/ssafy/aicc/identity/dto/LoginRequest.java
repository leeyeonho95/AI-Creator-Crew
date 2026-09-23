package com.ssafy.aicc.identity.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 자체 로그인. 프론트가 보내는 이름이 {@code remember} 라 그대로 받는다
 * (소셜·local 개발 로그인은 {@code rememberMe} 다).
 */
public record LoginRequest(
		@NotBlank String handle,
		@NotBlank String password,
		boolean remember
) {
}
