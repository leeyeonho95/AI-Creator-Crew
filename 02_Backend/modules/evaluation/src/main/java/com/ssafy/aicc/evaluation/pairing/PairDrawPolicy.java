package com.ssafy.aicc.evaluation.pairing;

import java.time.Duration;

/**
 * 추첨 수치. 결정 D15의 임시값이 기본값이며 확정되면 설정 파일만 바꾼다.
 * 추첨은 봉인 검증 대상이 아니므로(기술 스펙 3-4) 값을 바꿔도 과거 시즌 검증은 깨지지 않는다.
 *
 * @param weightOffset   {@code 1 / (matchCount + weightOffset)} 가중의 완충값
 * @param recentWindow   RECENT 모드의 등록 시각 범위
 * @param topFraction    TOP 모드의 상위 비율 (0 초과 1 이하)
 * @param nearGapPoints  NEAR 상한
 * @param farGapPoints   FAR 하한
 * @param goldMinMatches 골드 스탠다드 양측 최소 경기 수
 * @param minCandidates  세션 시작에 필요한 최소 후보 수. TOP 모드 절단의 하한으로도 쓴다
 */
public record PairDrawPolicy(
		int weightOffset,
		Duration recentWindow,
		double topFraction,
		int nearGapPoints,
		int farGapPoints,
		long goldMinMatches,
		int minCandidates
) {

	public static final PairDrawPolicy DEFAULT = new PairDrawPolicy(
			10, Duration.ofDays(30), 0.3d, 150, 400, 20L, 8);

	public PairDrawPolicy {
		if (weightOffset < 1) {
			throw new IllegalArgumentException("weightOffset must be at least 1");
		}
		if (recentWindow == null || recentWindow.isNegative() || recentWindow.isZero()) {
			throw new IllegalArgumentException("recentWindow must be positive");
		}
		if (topFraction <= 0 || topFraction > 1) {
			throw new IllegalArgumentException("topFraction must be within (0, 1]");
		}
		if (nearGapPoints <= 0 || farGapPoints <= nearGapPoints) {
			throw new IllegalArgumentException("gap bands must satisfy 0 < near < far");
		}
		if (goldMinMatches < 0) {
			throw new IllegalArgumentException("goldMinMatches must not be negative");
		}
		if (minCandidates < 2) {
			throw new IllegalArgumentException("minCandidates must be at least 2");
		}
	}

	public GapBand bandOf(long gapPoints) {
		return GapBand.of(gapPoints, nearGapPoints, farGapPoints);
	}
}
