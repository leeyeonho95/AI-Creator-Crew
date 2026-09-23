package com.ssafy.aicc.mentoring.service;

/**
 * 멘토 설정(가격·하루 한도·멘토 끄기)과 멘토 자격. <b>Mentoring 이 소유한다</b>(V35 {@code mentor_settings}).
 *
 * <p>설정 화면·내 프로필은 Identity 쪽 조립이지만 이 표를 직접 읽거나 쓰지 않고 이 포트만 부른다.
 * 같은 프로세스라 호출한 쪽 트랜잭션에 그대로 들어간다. Mentoring 을 떼어낼 때는 이 포트의 구현만
 * 원격 호출로 바꾼다(상위 설계 §5 조립 API).
 */
public interface MentorSettingsStore {

	/** 저장된 설정. 행이 없으면 모든 칸이 null·false 인 기본값이다 */
	Settings find(long userId);

	/**
	 * 보낸 칸만 바꾼다. null 인 칸은 그대로 둔다. 셋 다 null 이면 아무것도 안 한다.
	 */
	void update(long userId, Integer price, Integer dailyLimit, Boolean optedOut);

	/**
	 * 작품 성적으로 멘토 자격이 있는가. 창작자 랭킹·멘토 찾기와 같은 규칙이다 — 한 화풍에서 랭킹 자격 경기 수
	 * ({@code RatingDisclosure.RANK_ELIGIBLE_FROM})를 채운 작품이 3개 이상. 수동 부여({@code is_mentor})와 멘토
	 * 끄기는 여기서 보지 않는다.
	 */
	boolean qualifiedByRecord(long userId);

	/** @param price 없으면 기본 가격을 쓴다는 뜻이다 */
	record Settings(Integer price, Integer dailyLimit, boolean optedOut) {

		public static final Settings DEFAULT = new Settings(null, null, false);
	}
}
