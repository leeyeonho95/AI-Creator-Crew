package com.ssafy.aicc.evaluation.dto;

import com.ssafy.aicc.evaluation.application.StyleAvailability;

/**
 * 스타일별 투표 가능 여부(api.md 2.1). `reason`은 시작할 수 없을 때만 값이 있다.
 */
public record PlayAvailabilityResponse(
		String styleId,
		String displayName,
		int workCount,
		int maxPairs,
		boolean playable,
		String reason
) {

	public static PlayAvailabilityResponse from(StyleAvailability availability) {
		return new PlayAvailabilityResponse(
				String.valueOf(availability.styleTagId()),
				availability.displayName(),
				availability.workCount(),
				availability.maxPairs(),
				availability.playable(),
				availability.reason());
	}
}
