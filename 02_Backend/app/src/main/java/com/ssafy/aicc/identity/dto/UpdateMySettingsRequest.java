package com.ssafy.aicc.identity.dto;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonProperty;

import com.ssafy.aicc.identity.service.MySettingsQuery;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 화면이 <b>바뀐 칸만</b> 보낸다(`Partial<Settings>`). 그래서 모든 필드가 nullable 이고
 * <b>null 은 「안 바꾼다」는 뜻</b>이다.
 *
 * <p>{@code profileImage} 는 받기만 하고 쓰지 않는다. 화면의 「사진 지우기」가
 * {@code {profileImage: null}} 을 보내는데, 업로드 경로가 없어 값이 늘 null 이라
 * 지울 것도 없다. 필드를 빼면 그 요청이 400 이 된다.
 */
public record UpdateMySettingsRequest(
		@Size(min = 2, max = 12, message = "닉네임은 2~12자입니다.") String nickname,
		String profileImage,
		Boolean publicProfile,
		Boolean rankVisible,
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

	public record Mentor(Boolean active, @Positive Integer price, @Positive Integer dailyLimit) {
	}

	public record Notify(
			Boolean mentoringRequest, Boolean mentoringAnswer, Boolean tierChange, Boolean weeklyDigest) {
	}

	/** 화면은 소문자를 보내고 DB 는 대문자를 쓴다. 값 검증은 서비스가 한다. */
	public MySettingsQuery.Patch toPatch() {
		return new MySettingsQuery.Patch(
				publicProfile,
				rankVisible,
				promptDefault == null ? null : promptDefault.toUpperCase(Locale.ROOT),
				mentor == null ? null : mentor.price(),
				mentor == null ? null : mentor.dailyLimit(),
				// 화면의 「멘토링 받기」는 켜기가 아니라 **끄기**다. 자격은 계산으로 나온다
				mentor == null || mentor.active() == null ? null : !mentor.active(),
				notifications == null ? null : notifications.mentoringRequest(),
				notifications == null ? null : notifications.mentoringAnswer(),
				notifications == null ? null : notifications.tierChange(),
				notifications == null ? null : notifications.weeklyDigest());
	}
}
