package com.ssafy.aicc.evaluation.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.ssafy.aicc.evaluation.pairing.PlayMode;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 투표 세션 시작 요청(api.md 2.3).
 *
 * @param styleId     `tags.category = 'STYLE'`인 태그의 ID. 공통 규칙대로 문자열이다
 * @param targetPairs 10, 20, 또는 비움(계속). 다른 값은 `VALIDATION_FAILED`다
 */
public record PlayStartRequest(
		@NotBlank(message = "스타일 ID는 필수입니다.") @Pattern(regexp = ID_PATTERN, message = "스타일 ID 형식이 아닙니다.") String styleId,
		@NotNull(message = "모드는 필수입니다.") PlayMode mode,
		Integer targetPairs
) {

	/**
	 * 최대 18자리. 19자리를 허용하면 형식은 통과하고 {@code Long.parseLong}에서 터져 500이 된다.
	 * 18자리는 언제나 {@code long}에 들어간다.
	 */
	private static final String ID_PATTERN = "^[1-9][0-9]{0,17}$";

	private static final int SHORT_ROUND = 10;
	private static final int LONG_ROUND = 20;

	public long styleTagId() {
		return Long.parseLong(styleId);
	}

	// @JsonIgnore가 없으면 Jackson이 이 getter를 프로퍼티로 잡아 OpenAPI 요청 스키마에
	// targetPairsAllowed라는 없는 필드가 생긴다. Bean Validation은 그대로 동작한다.
	@JsonIgnore
	@AssertTrue(message = "targetPairs는 10 또는 20이거나 비어 있어야 합니다.")
	public boolean isTargetPairsAllowed() {
		return targetPairs == null || targetPairs == SHORT_ROUND || targetPairs == LONG_ROUND;
	}
}
