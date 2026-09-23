package com.ssafy.aicc.identity.service;

/**
 * 내 정보 화면(프론트 `SettingsSchema`).
 *
 * @param handle       `users.handle` (V17). `MyProfileView` 와 같은 값이다
 * @param profileImage 업로드 경로가 아직 없어 늘 null 이다. 컬럼은 V16 에 있다
 * @param mentor       멘토가 아니면 <b>객체째 null</b>이다 — 화면이 「없으면 이 칸이 아예 안 나온다」로 쓴다
 */
public record MySettingsView(
		String nickname,
		String handle,
		String profileImage,
		boolean publicProfile,
		boolean rankVisible,
		String promptDefault,
		Mentor mentor,
		/** 이름이 notify 가 아니다 — 접근자가 Object.notify() 와 충돌한다. */
		Notify notifications
) {

	public record Mentor(boolean active, int price, int dailyLimit) {
	}

	public record Notify(
			boolean mentoringRequest, boolean mentoringAnswer, boolean tierChange, boolean weeklyDigest) {
	}
}
