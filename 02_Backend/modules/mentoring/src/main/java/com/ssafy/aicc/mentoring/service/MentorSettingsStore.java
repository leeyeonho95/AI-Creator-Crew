package com.ssafy.aicc.mentoring.service;

/**
 * 멘토 설정(가격·하루 한도·멘토 끄기). <b>Mentoring 이 소유한다</b>(V35·V53 {@code mentoring.mentor_settings}).
 *
 * <p>내 설정·내 프로필은 app 의 조립이다. app 단독이면 이 포트를 같은 프로세스에서, MSA 스택이면 Mentoring 내부 API
 * ({@code /internal/v1/users/{id}/mentoring-profile}, {@code mentor-settings})로 부른다(6단계 정책 2). 멘토 자격(성적)은 Evaluation
 * 몫이라 여기 없다.
 */
public interface MentorSettingsStore {

	/** 저장된 설정. 행이 없으면 모든 칸이 null·false 인 기본값이다 */
	Settings find(long userId);

	/**
	 * 보낸 칸만 바꾼다. null 인 칸은 그대로 둔다. 셋 다 null 이면 아무것도 안 한다.
	 */
	void update(long userId, Integer price, Integer dailyLimit, Boolean optedOut);

	/** @param price 없으면 기본 가격을 쓴다는 뜻이다 */
	record Settings(Integer price, Integer dailyLimit, boolean optedOut) {

		public static final Settings DEFAULT = new Settings(null, null, false);
	}
}
