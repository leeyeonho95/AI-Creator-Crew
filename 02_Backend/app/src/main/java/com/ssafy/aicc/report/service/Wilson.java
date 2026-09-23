package com.ssafy.aicc.report.service;

/**
 * 비율의 Wilson 점수 구간. 강약 판정에 쓴다(문서 §6.7.5).
 *
 * <p><b>「평균보다 1.4배 자주 진다」는 대부분 거짓이다.</b> 30경기에서 16패면 패율 53% 인데 이
 * 표본의 95% 구간은 대략 [36%, 70%] 다 — 동전 던지기와 구분이 안 되는 값을 소수점까지 찍어
 * 보여주면 정밀해 보여서 더 나쁘다. 그래서 리프트 임계값이 아니라 <b>구간이 기준선을
 * 넘는지</b>로 판정한다. 표본이 작으면 구간이 넓어져 저절로 걸러진다.
 *
 * <p>정규근사(Wald)를 쓰지 않는다. 전패·전승에서 폭이 0 이 되어 「확실하다」고 단정해버린다.
 *
 * <p><b>프론트 {@code shared/lib/wilson.ts} 와 한 벌이다.</b> 정의가 갈리면 화면이 서버와 다른
 * 결론을 그린다. 판정은 서버가 하고 그쪽은 같은 식을 미리보기에만 쓴다.
 */
final class Wilson {

	/** 95% */
	private static final double Z = 1.96;

	private Wilson() {
	}

	/** 성공 {@code k} 회 / 시행 {@code n} 회의 구간. 시행이 없으면 [0, 1] — 아무 말도 못 한다 */
	static Interval of(long k, long n) {
		if (n <= 0) {
			return new Interval(0.0, 1.0);
		}
		double p = (double) k / n;
		double z2 = Z * Z;
		double denominator = 1 + z2 / n;
		double center = (p + z2 / (2 * n)) / denominator;
		double half = (Z / denominator) * Math.sqrt(p * (1 - p) / n + z2 / (4.0 * n * n));
		return new Interval(Math.max(0, center - half), Math.min(1, center + half));
	}

	record Interval(double lower, double upper) {
	}
}
