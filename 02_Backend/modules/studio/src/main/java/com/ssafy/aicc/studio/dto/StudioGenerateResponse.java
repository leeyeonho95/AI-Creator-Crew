package com.ssafy.aicc.studio.dto;

import com.ssafy.aicc.studio.application.StudioGenerateResult;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 202 응답(프론트 `GenerateAckSchema`).
 *
 * <p>프론트가 잔액을 빼서 계산하지 않는다 — 다른 탭에서 동시에 쓰면 어긋난다. 서버가 잡아둔
 * 금액과 남은 잔액을 그대로 준다.
 */
public record StudioGenerateResponse(
		@Schema(description = "폴링에 쓰는 요청 식별자(UUID)", example = "3f2a8c1e-0000-4000-8000-000000000000")
		String jobId,

		@Schema(description = "잡아둔 토큰. 정산은 소각 서명 뒤에 한다", example = "3")
		int holdAmount,

		@Schema(description = "홀드를 뺀 가용 잔액. 체인 미연동 상태에서는 0이 나간다", example = "7")
		long balanceAfterHold
) {

	public static StudioGenerateResponse from(StudioGenerateResult result) {
		return new StudioGenerateResponse(result.jobId(), result.holdAmount(), result.balanceAfterHold());
	}
}
