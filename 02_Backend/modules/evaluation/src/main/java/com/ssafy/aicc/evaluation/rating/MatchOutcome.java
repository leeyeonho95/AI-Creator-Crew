package com.ssafy.aicc.evaluation.rating;

/**
 * 한 경기의 계산 결과. 승자와 패자의 갱신 값과 사용한 알고리즘 버전을 담는다.
 */
public record MatchOutcome(RatingUpdate winner, RatingUpdate loser, String algorithmVersion) {

	public MatchOutcome {
		if (winner == null || loser == null) {
			throw new IllegalArgumentException("winner and loser must not be null");
		}
		if (algorithmVersion == null || algorithmVersion.isBlank()) {
			throw new IllegalArgumentException("algorithmVersion must not be blank");
		}
	}
}
