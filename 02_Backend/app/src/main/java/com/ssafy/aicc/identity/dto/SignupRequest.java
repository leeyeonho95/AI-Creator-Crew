package com.ssafy.aicc.identity.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 자체 가입. 프론트 `useSignup` 이 보내는 그대로다.
 *
 * <p>길이·형식은 {@code LocalAccountService} 가 본다 - 화면과 서버가 같은 규칙을 두 벌로
 * 들고 있으면 한쪽만 바뀐다.
 */
public record SignupRequest(
		@NotBlank String handle,
		@NotBlank String password,
		@NotBlank String nickname
) {
}
