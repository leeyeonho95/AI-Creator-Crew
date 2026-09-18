package com.ssafy.aicc.evaluation.dto;

import com.ssafy.aicc.evaluation.pairing.PlayMode;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 투표 세션 시작 요청(api.md 2.3).
 *
 * @param styleId     `tags.category = 'STYLE'`인 태그의 ID. 공통 규칙대로 문자열이다
 * @param targetPairs 1~20, 또는 비움(계속)
 */
public record PlayStartRequest(
		@NotBlank(message = "스타일 ID는 필수입니다.") @Pattern(regexp = ID_PATTERN, message = "스타일 ID 형식이 아닙니다.") String styleId,
		@NotNull(message = "모드는 필수입니다.") PlayMode mode,
		@Min(value = 1, message = "targetPairs는 1 이상이어야 합니다.")
		@Max(value = 20, message = "targetPairs는 20 이하여야 합니다.")
		Integer targetPairs
) {

	/**
	 * 최대 18자리. 19자리를 허용하면 형식은 통과하고 {@code Long.parseLong}에서 터져 500이 된다.
	 * 18자리는 언제나 {@code long}에 들어간다.
	 */
	private static final String ID_PATTERN = "^[1-9][0-9]{0,17}$";

	public long styleTagId() {
		return Long.parseLong(styleId);
	}

}
