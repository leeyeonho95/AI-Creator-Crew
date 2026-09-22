package com.ssafy.aicc.identity.service;

/**
 * 설정을 읽고 쓴다.
 *
 * <p><b>JPA 를 쓰지 않는다.</b> V16 이 더한 컬럼 열 개를 `User` 엔티티에 매핑하면 identity 모듈의
 * 도메인이 화면 설정으로 부풀고, 닉네임·지갑처럼 규칙이 있는 필드와 단순 토글이 한 클래스에 섞인다.
 * `ddl-auto: validate` 는 <b>매핑된 컬럼만</b> 확인하므로 매핑하지 않아도 문제가 없다.
 */
public interface MySettingsQuery {

	Settings find(long userId);

	/** null 인 칸은 건드리지 않는다. 화면이 바뀐 것만 보내기 때문이다(`Partial<Settings>`). */
	void update(long userId, Patch patch);

	record Settings(
			String nickname,
			String handle,
			String profileImage,
			boolean publicProfile,
			boolean rankVisible,
			String promptDefault,
			boolean isMentor,
			Integer mentorPrice,
			Integer mentorDailyLimit,
			boolean notifyMentoringRequest,
			boolean notifyMentoringAnswer,
			boolean notifyTierChange,
			boolean notifyWeeklyDigest
	) {
	}

	record Patch(
			Boolean publicProfile,
			Boolean rankVisible,
			String promptDefault,
			Integer mentorPrice,
			Integer mentorDailyLimit,
			Boolean notifyMentoringRequest,
			Boolean notifyMentoringAnswer,
			Boolean notifyTierChange,
			Boolean notifyWeeklyDigest
	) {

		/** 바꿀 것이 하나도 없으면 UPDATE 를 아예 보내지 않는다. */
		public boolean isEmpty() {
			return publicProfile == null && rankVisible == null && promptDefault == null
					&& mentorPrice == null && mentorDailyLimit == null
					&& notifyMentoringRequest == null && notifyMentoringAnswer == null
					&& notifyTierChange == null && notifyWeeklyDigest == null;
		}
	}
}
