package com.ssafy.aicc.mentoring.service;

/**
 * 멘토링의 숫자를 한 곳에 둔다.
 *
 * <p><b>같은 값이 세 군데에 따로 박혀 있었다.</b> 하루 한도의 기본값을 멘토 목록과 받은
 * 요청함은 3 으로, 설정 화면은 0 으로 읽고 있었다 — 같은 멘토가 화면에 따라 「하루 3건」과
 * 「하루 0건」으로 보였다. 설정의 0 은 컨트랙트가 받는 범위(1~10) 밖이라 「체인에 반영」이
 * 영영 눌리지 않았다.
 *
 * <p>범위는 {@code MentoringEscrow} 가 {@code InvalidPrice}·{@code InvalidDailyCap} 으로
 * 되돌리는 경계다. <b>여기를 고치면 컨트랙트도 같이 고쳐야 한다.</b>
 */
public final class MentoringPolicy {

	/** 멘토가 한도를 안 정했을 때. 기술 스펙 0장 확정값 */
	public static final int DEFAULT_DAILY_LIMIT = 3;

	/**
	 * 멘토가 단가를 안 정했을 때의 출발값.
	 *
	 * <p><b>가입 보상(40 T) 안에 들어가는 값이어야 한다.</b> 갓 가입한 사람이 투표를 돌리지
	 * 않고도 한 건은 물어볼 수 있어야 「예치 → 답변 → 정산」이 한 번에 보인다. 50 으로 두면
	 * 가입 직후에는 한 건도 못 산다. (2026-09-22 가상용님 결정)
	 *
	 * <p>기존 멘토는 {@code V24__backfill_mentor_price.sql} 이 같은 값으로 채워 뒀다 —
	 * <b>여기를 고치면 그 마이그레이션과 갈린다.</b> 이미 나간 백필은 되돌리지 않으므로,
	 * 바꿀 때는 새 백필을 한 장 더 쓴다.
	 */
	public static final int DEFAULT_PRICE = 30;

	/**
	 * 단가를 아직 안 정한 상태. <b>「공짜」가 아니라 「미정」이다</b> — 화면이 그렇게 읽고
	 * 요청을 막는다({@link #priceSet(int)}). 컨트랙트도 0 은 {@code InvalidPrice} 로 되돌린다.
	 */
	public static final int PRICE_UNSET = 0;

	/** 컨트랙트가 받는 범위 */
	public static final int MIN_PRICE = 1;
	public static final int MAX_PRICE = 1000;
	public static final int MIN_DAILY_LIMIT = 1;
	public static final int MAX_DAILY_LIMIT = 10;

	private MentoringPolicy() {
	}

	/** 단가를 정했는가. 안 정했으면 요청을 받을 수 없다 */
	public static boolean priceSet(int price) {
		return price >= MIN_PRICE;
	}
}
