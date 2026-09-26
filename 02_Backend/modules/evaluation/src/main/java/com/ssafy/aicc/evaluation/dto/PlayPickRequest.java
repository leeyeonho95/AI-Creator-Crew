package com.ssafy.aicc.evaluation.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 선택 제출 요청(api.md 2.5).
 *
 * @param winnerId  Pair의 {@code a} 또는 {@code b}. 공통 규칙대로 ID는 문자열이다
 * @param elapsedMs Pair가 보인 뒤 선택까지 걸린 시간. 어뷰징 판정(QLT-04)의 원자료라 상한을 둔다
 */
public record PlayPickRequest(
		@NotBlank(message = "비교 쌍 식별자는 필수입니다.") String pairId,
		@NotBlank(message = "작품 ID는 필수입니다.") @Pattern(regexp = ID_PATTERN, message = "작품 ID 형식이 아닙니다.") String winnerId,
		@NotNull(message = "선택까지 걸린 시간은 필수입니다.")
		@Min(value = 0, message = "선택까지 걸린 시간은 0 이상이어야 합니다.")
		@Max(value = 600_000, message = "선택까지 걸린 시간은 600000 이하여야 합니다.")
		Integer elapsedMs
) {

	/**
	 * 최대 18자리. 19자리를 허용하면 형식은 통과하고 {@code Long.parseLong}에서 터져 500이 된다.
	 * 18자리는 언제나 {@code long}에 들어간다.
	 */
	private static final String ID_PATTERN = "^[1-9][0-9]{0,17}$";

	public long winnerArtworkId() {
		return Long.parseLong(winnerId);
	}
}
