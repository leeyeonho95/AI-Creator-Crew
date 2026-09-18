package com.ssafy.aicc.evaluation.rating;

/**
 * 정수 전용 Elo 구현. 블록체인 기술 스펙 4-2의 수치 결정론 규약을 그대로 따른다.
 *
 * <pre>
 * d          = trunc_toward_zero((R_opponent − R_self) / 1000), clamp ±maxDiffPoints
 * E_ppm      = TABLE[d + maxDiffPoints]
 * delta_win  = K_win  × (1_000_000 − E_win_ppm) / 1_000_000     (정수 절단)
 * delta_lose = K_lose × (0 − E_lose_ppm)        / 1_000_000     (정수 절단, 음수)
 * R'         = max(floor, R + delta)
 * </pre>
 *
 * <p>K는 각 작품의 경기 수로 각자 정하므로 제로섬이 아니다. 부동소수점을 어디에도 쓰지 않는다.
 */
public final class IntegerEloCalculator implements RatingCalculator {

	private static final long MILLI_PER_POINT = 1_000L;

	private final EloParameters parameters;
	private final ExpectedScoreTable table;

	public IntegerEloCalculator(EloParameters parameters, ExpectedScoreTable table) {
		if (parameters == null || table == null) {
			throw new IllegalArgumentException("parameters and table must not be null");
		}
		if (table.maxDiffPoints() != parameters.maxDiffPoints()) {
			throw new IllegalArgumentException("table range " + table.maxDiffPoints()
					+ " does not match parameters " + parameters.maxDiffPoints());
		}
		if (!table.sha256().equals(parameters.expectedScoreTableSha256())) {
			throw new IllegalStateException("Expected score table hash mismatch: parameters="
					+ parameters.expectedScoreTableSha256() + ", table=" + table.sha256());
		}
		this.parameters = parameters;
		this.table = table;
	}

	/** elo-int-v1. 커밋된 테이블을 읽고 해시를 검증한다. */
	public static IntegerEloCalculator v1() {
		return new IntegerEloCalculator(
				EloParameters.V1,
				ExpectedScoreTable.load(ExpectedScoreTable.V1_RESOURCE, EloParameters.V1.maxDiffPoints())
		);
	}

	@Override
	public String algorithmVersion() {
		return parameters.algorithmVersion();
	}

	@Override
	public long initialRatingMilli() {
		return parameters.initialRatingMilli();
	}

	public EloParameters parameters() {
		return parameters;
	}

	@Override
	public MatchOutcome apply(RatingState winner, RatingState loser) {
		if (winner == null || loser == null) {
			throw new IllegalArgumentException("winner and loser must not be null");
		}

		long winnerExpected = table.expectedPpm(pointDiff(winner.ratingMilli(), loser.ratingMilli()));
		long loserExpected = table.expectedPpm(pointDiff(loser.ratingMilli(), winner.ratingMilli()));

		long winnerK = parameters.kFactorMilli(winner.matchCount());
		long loserK = parameters.kFactorMilli(loser.matchCount());

		long winnerDelta = winnerK * (ExpectedScoreTable.SCALE_PPM - winnerExpected) / ExpectedScoreTable.SCALE_PPM;
		long loserDelta = loserK * (0L - loserExpected) / ExpectedScoreTable.SCALE_PPM;

		return new MatchOutcome(
				update(winner, winnerDelta, winnerK),
				update(loser, loserDelta, loserK),
				parameters.algorithmVersion()
		);
	}

	/**
	 * (상대 − 자신)을 점수 단위로 0 방향 절단한다. 절댓값을 나눈 뒤 부호를 다시 붙여
	 * floor와 절단이 갈리는 음수 구간을 명시적으로 처리한다.
	 */
	static long pointDiff(long selfMilli, long opponentMilli) {
		long raw = opponentMilli - selfMilli;
		long quotient = Math.abs(raw) / MILLI_PER_POINT;
		return raw < 0 ? -quotient : quotient;
	}

	private RatingUpdate update(RatingState before, long rawDelta, long kFactor) {
		long after = Math.max(parameters.floorMilli(), before.ratingMilli() + rawDelta);
		return new RatingUpdate(
				before.ratingMilli(),
				after,
				after - before.ratingMilli(),
				kFactor,
				before.matchCount()
		);
	}
}
