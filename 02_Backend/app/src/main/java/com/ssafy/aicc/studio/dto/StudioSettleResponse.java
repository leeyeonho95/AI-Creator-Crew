package com.ssafy.aicc.studio.dto;

import com.ssafy.aicc.studio.application.StudioSettleResult;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 정산 결과. 프론트 `SettleAckSchema` 와 <b>칸 이름·개수가 같아야 한다</b> —
 * 다르면 zod 파싱이 실패해 화면이 오류로 떨어진다.
 */
public record StudioSettleResponse(
		@Schema(description = "CONFIRMED | PENDING", example = "CONFIRMED")
		String status,

		@Schema(description = "소비 뒤 가용 잔액. 모르면 null", example = "17")
		Long balanceAfterSpend
) {

	public static StudioSettleResponse from(StudioSettleResult result) {
		return new StudioSettleResponse(
				result.confirmed() ? "CONFIRMED" : "PENDING", result.balanceAfterSpend());
	}
}
