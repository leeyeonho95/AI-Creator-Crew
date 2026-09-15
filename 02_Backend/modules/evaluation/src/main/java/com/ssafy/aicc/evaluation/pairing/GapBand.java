package com.ssafy.aicc.evaluation.pairing;

/**
 * 두 작품의 Rating 차이 구간. 10쌍 블록당 NEAR 7, MID 2, FAR 1의 분포를 맞춘다(VOT-05, QLT-03).
 */
public enum GapBand {

	/** 정보량이 가장 큰 구간. 기본값 150점 미만 */
	NEAR,

	/** 완충 구간. 기본값 150점 이상 400점 미만 */
	MID,

	/** 결과가 거의 정해진 구간. 골드 스탠다드가 이 안에 섞인다. 기본값 400점 이상 */
	FAR;

	/**
	 * 점수차 절댓값으로 구간을 판정한다.
	 *
	 * @param gapPoints     두 Rating의 차이 (점수 단위, 부호 무관)
	 * @param nearGapPoints NEAR 상한 (미포함)
	 * @param farGapPoints  FAR 하한 (포함)
	 */
	public static GapBand of(long gapPoints, int nearGapPoints, int farGapPoints) {
		long gap = Math.abs(gapPoints);
		if (gap < nearGapPoints) {
			return NEAR;
		}
		if (gap < farGapPoints) {
			return MID;
		}
		return FAR;
	}
}
