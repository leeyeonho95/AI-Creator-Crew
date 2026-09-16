package com.ssafy.aicc.evaluation.rating;

/**
 * 시즌 봉인 시 해시로 고정되는 Elo 파라미터. 블록체인 기술 스펙 4-1의 확정값이다.
 *
 * <p>값 하나라도 바꾸면 과거 시즌 재계산이 달라지므로 새 {@code algorithmVersion}으로 새 상수를 만든다.
 * 기존 상수는 수정하지 않는다.
 */
public record EloParameters(
		String algorithmVersion,
		long initialRatingMilli,
		long newKFactorMilli,
		long establishedKFactorMilli,
		long establishedMatchCount,
		int maxDiffPoints,
		long floorMilli,
		String expectedScoreTableSha256
) {

	/**
	 * elo-int-v1. 초기 1000, K 32/16(경기 20회 기준), 점수차 ±800 포화, 하한 0.
	 * 테이블 해시는 {@link ExpectedScoreTable#sha256()}의 정규 직렬화 기준이다.
	 */
	public static final EloParameters V1 = new EloParameters(
			"elo-int-v1",
			1_000_000L,
			32_000L,
			16_000L,
			20L,
			800,
			0L,
			"9cc5b65185f553fdff323841fa4555f8719e5299807a34df1391dd90d56d6cf5"
	);

	public EloParameters {
		if (algorithmVersion == null || algorithmVersion.isBlank()) {
			throw new IllegalArgumentException("algorithmVersion must not be blank");
		}
		if (initialRatingMilli < floorMilli) {
			throw new IllegalArgumentException("initialRatingMilli must not be below floorMilli");
		}
		if (newKFactorMilli <= 0 || establishedKFactorMilli <= 0) {
			throw new IllegalArgumentException("K factors must be positive");
		}
		if (establishedMatchCount < 0) {
			throw new IllegalArgumentException("establishedMatchCount must not be negative");
		}
		if (maxDiffPoints <= 0) {
			throw new IllegalArgumentException("maxDiffPoints must be positive");
		}
		if (expectedScoreTableSha256 == null || expectedScoreTableSha256.isBlank()) {
			throw new IllegalArgumentException("expectedScoreTableSha256 must not be blank");
		}
	}

	/** "이 경기 이전까지의 경기 수"로 K를 정한다. 경계값(20회)은 안정 K다. */
	public long kFactorMilli(long matchCountBefore) {
		return matchCountBefore < establishedMatchCount ? newKFactorMilli : establishedKFactorMilli;
	}

	/** 테이블 파일을 교체했을 때 해시만 바꾼 사본. 픽스처 생성기와 테스트가 쓴다. */
	public EloParameters withExpectedScoreTableSha256(String sha256) {
		return new EloParameters(
				algorithmVersion,
				initialRatingMilli,
				newKFactorMilli,
				establishedKFactorMilli,
				establishedMatchCount,
				maxDiffPoints,
				floorMilli,
				sha256
		);
	}
}
