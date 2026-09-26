package com.ssafy.aicc.identity.dto;

public record NicknameAvailabilityResponse(
		boolean available,
		String reason
) {

	private static final String DUPLICATE_REASON = "이미 사용 중인 닉네임입니다.";

	public static NicknameAvailabilityResponse of(boolean available) {
		return new NicknameAvailabilityResponse(available, available ? null : DUPLICATE_REASON);
	}
}
