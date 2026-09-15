package com.ssafy.aicc.evaluation.session;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.ssafy.aicc.evaluation.pairing.PairDrawPolicy;

/**
 * 투표 세션과 추첨 수치. `aicc.evaluation.play.*`로 바인딩한다. 값은 결정 D15의 임시값이다.
 */
@ConfigurationProperties("aicc.evaluation.play")
public record PlaySessionProperties(
		Duration sessionTtl,
		Duration completedTtl,
		int maxPrefetch,
		int minCandidates,
		int weightOffset,
		Duration recentWindow,
		double topFraction,
		int nearGapPoints,
		int farGapPoints,
		long goldMinMatches
) {

	public PlaySessionProperties {
		if (sessionTtl == null || sessionTtl.isNegative() || sessionTtl.isZero()) {
			throw new IllegalArgumentException("sessionTtl must be positive");
		}
		if (completedTtl == null || completedTtl.isNegative() || completedTtl.isZero()) {
			throw new IllegalArgumentException("completedTtl must be positive");
		}
		if (maxPrefetch < 1) {
			throw new IllegalArgumentException("maxPrefetch must be at least 1");
		}
	}

	public PairDrawPolicy toDrawPolicy() {
		return new PairDrawPolicy(
				weightOffset, recentWindow, topFraction, nearGapPoints, farGapPoints, goldMinMatches, minCandidates);
	}
}
