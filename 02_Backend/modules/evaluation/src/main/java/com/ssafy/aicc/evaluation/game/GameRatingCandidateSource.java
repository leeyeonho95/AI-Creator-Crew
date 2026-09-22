package com.ssafy.aicc.evaluation.game;

import java.util.List;

/**
 * 레이팅 게임 후보를 주는 포트. app 이 JDBC 로 구현한다.
 *
 * <p>구현체가 거는 조건 — {@code status = ACTIVE}, {@code hidden = false}, 레이팅 행이 있을 것.
 *
 * <p><b>랭킹 노출 문턱(20경기)은 걸지 않는다.</b> 게임은 순위를 말하는 자리가 아니라 두 작품 중
 * 어느 쪽이 높은지 묻는 자리다. 문턱을 걸면 데이터가 적은 지금 문제를 한 장도 못 만든다.
 */
public interface GameRatingCandidateSource {

	/**
	 * @param excludedCreatorId 이 사람의 작품은 빼고 준다. 자기 작품 레이팅은 이미 안다
	 */
	List<GameRatingCandidate> candidates(long excludedCreatorId);
}
