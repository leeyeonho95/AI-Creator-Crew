package com.ssafy.aicc.identity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateNicknameRequest(
		@NotBlank
		@Size(min = 2, max = 12)
		String nickname
) {
}
