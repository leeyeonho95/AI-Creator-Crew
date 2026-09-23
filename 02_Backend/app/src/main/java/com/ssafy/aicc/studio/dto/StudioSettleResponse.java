package com.ssafy.aicc.studio.dto;

import com.ssafy.aicc.studio.service.StudioSettleView;

/** 프론트 `SettleAckSchema` 그대로다. */
public record StudioSettleResponse(String status, Long balanceAfterSpend) {

	public static StudioSettleResponse from(StudioSettleView view) {
		return new StudioSettleResponse(view.status().name(), view.balanceAfterSpend());
	}
}
