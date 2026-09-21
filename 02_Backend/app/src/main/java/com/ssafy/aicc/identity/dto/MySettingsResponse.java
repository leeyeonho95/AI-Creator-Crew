package com.ssafy.aicc.identity.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import com.ssafy.aicc.identity.service.MySettingsView;

/** 프론트 `SettingsSchema` 그대로다. */
public record MySettingsResponse(
		String nickname,
		String handle,
		String profileImage,
		boolean publicProfile,
		boolean rankVisible,
		String promptDefault,
		Mentor mentor,
	/**
	 * <b>이름이 {@code notify} 가 아니다.</b> 레코드 컴포넌트를 {@code notify} 로 두면
	 * 접근자가 {@code Object.notify()} 와 충돌해 컴파일이 깨진다(final 메서드라 덮을 수 없다).
	 * JSON 키는 화면 계약대로 {@code notify} 여야 하므로 애너테이션으로 맞춘다.
	 */
	@JsonProperty("notify")
	Notify notifications
) {

	public record Mentor(boolean active, int price, int dailyLimit) {
	}

	public record Notify(
			boolean mentoringRequest, boolean mentoringAnswer, boolean tierChange, boolean weeklyDigest) {
	}

	public static MySettingsResponse from(MySettingsView view) {
		return new MySettingsResponse(
				view.nickname(),
				view.handle(),
				view.profileImage(),
				view.publicProfile(),
				view.rankVisible(),
				view.promptDefault(),
				view.mentor() == null ? null
						: new Mentor(view.mentor().active(), view.mentor().price(), view.mentor().dailyLimit()),
				new Notify(
						view.notifications().mentoringRequest(),
						view.notifications().mentoringAnswer(),
						view.notifications().tierChange(),
						view.notifications().weeklyDigest()));
	}
}
