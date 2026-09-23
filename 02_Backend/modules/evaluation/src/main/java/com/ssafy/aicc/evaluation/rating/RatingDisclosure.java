package com.ssafy.aicc.evaluation.rating;

/**
 * Rating 공개 기준(RTG-02, api.md 3.1). 경기 수가 적은 작품의 점수는 표본이 모자라 오해를 부르므로
 * 10회 미만이면 아예 내려보내지 않는다.
 *
 * <p><b>랭킹 기준을 20 에서 10 으로 내렸다(2026-09-23).</b> 둘이 갈려 있으면 점수는 보이는데
 * 순위는 「-」인 구간이 10경기나 생긴다. 사용자는 「내 점수가 1,165 인데 왜 순위가 없냐」고
 * 묻게 되고, 답이 「열 판 더 해야 한다」인데 화면 어디에도 그 말이 없었다.
 * 두 기준을 같은 수로 맞추면 <b>점수가 보이는 순간 순위도 보인다.</b>
 */
public final class RatingDisclosure {

	/** 이 횟수 미만이면 "측정 중"이라 점수를 공개하지 않는다. */
	public static final int VISIBLE_FROM = 10;

	/** 이 횟수 이상이어야 랭킹에 오른다. **`VISIBLE_FROM` 과 같은 값으로 둔다** */
	public static final int RANK_ELIGIBLE_FROM = VISIBLE_FROM;

	private static final long MILLI_PER_POINT = 1_000L;
	private static final int WIN_RATE_SCALE = 10_000;

	private RatingDisclosure() {
	}

	public static boolean measuring(long matchCount) {
		return matchCount < VISIBLE_FROM;
	}

	public static boolean rankEligible(long matchCount) {
		return matchCount >= RANK_ELIGIBLE_FROM;
	}

	/** 공개용 점수. 측정 중이면 null이다. 변환은 0 방향 절단이다. */
	public static Integer publicPoints(long ratingMilli, long matchCount) {
		if (measuring(matchCount)) {
			return null;
		}
		return Math.toIntExact(ratingMilli / MILLI_PER_POINT);
	}

	/**
	 * 공개용 승률. 측정 중이면 null이다. 소수점 넷째 자리 반올림이며 표시용이라 봉인 대상이 아니다
	 * (점수와 달리 0 방향 절단을 쓰지 않는다).
	 */
	public static Double publicWinRate(long wins, long matchCount) {
		if (matchCount <= 0 || measuring(matchCount)) {
			return null;
		}
		return Math.round((double) wins / matchCount * WIN_RATE_SCALE) / (double) WIN_RATE_SCALE;
	}
}
