package com.ssafy.aicc.identity.dto;

/** 아이디 중복 확인. {@link NicknameAvailabilityResponse} 와 같은 모양이다. */
public record HandleAvailabilityResponse(
		boolean available,
		String reason
) {

	private static final String UNAVAILABLE_REASON = "이미 사용 중인 아이디입니다.";

	public static HandleAvailabilityResponse of(boolean available) {
		return new HandleAvailabilityResponse(available, available ? null : UNAVAILABLE_REASON);
	}
}
