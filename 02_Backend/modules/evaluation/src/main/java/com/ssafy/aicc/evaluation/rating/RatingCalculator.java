package com.ssafy.aicc.evaluation.rating;

/**
 * 승패 하나를 두 작품의 Rating에 반영하는 계산 경계.
 *
 * <p>구현체는 결정론적이어야 한다. 같은 입력 순서에 대해 언어·플랫폼과 무관하게 같은 결과를 내야 하며,
 * 이 성질이 시즌 봉인 검증(브라우저 재계산과 체인 값 대조)의 전제다. 알고리즘을 바꾸려면 새
 * {@link #algorithmVersion()}으로 새 구현체를 추가하고 저장된 이력은 그대로 둔다.
 */
public interface RatingCalculator {

	/** rating_history.algorithm_version, artwork_ratings.algorithm_version에 기록되는 값. */
	String algorithmVersion();

	/** 첫 경기 전 작품이 갖는 Rating. artwork_ratings 행을 지연 생성할 때 쓴다. */
	long initialRatingMilli();

	/**
	 * 승자와 패자의 현재 상태로 갱신 결과를 계산한다. 무승부는 없다.
	 *
	 * @param winner 승자의 경기 전 상태
	 * @param loser  패자의 경기 전 상태
	 */
	MatchOutcome apply(RatingState winner, RatingState loser);
}
