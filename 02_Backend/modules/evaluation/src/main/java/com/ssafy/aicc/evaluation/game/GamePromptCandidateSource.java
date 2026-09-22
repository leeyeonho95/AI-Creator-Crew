package com.ssafy.aicc.evaluation.game;

import java.util.List;

/**
 * 프롬프트 게임 후보를 주는 포트. evaluation 모듈은 artwork 테이블을 모르므로 app 이 구현한다.
 * {@link com.ssafy.aicc.evaluation.pairing.PairCandidateSource} 와 같은 얼개다.
 *
 * <p>구현체가 거는 조건 — {@code status = ACTIVE}, {@code hidden = false},
 * {@code prompt_visibility = 'PUBLIC'}, 프롬프트 글이 비어 있지 않을 것.
 */
public interface GamePromptCandidateSource {

	/**
	 * @param excludedCreatorId 이 사람의 작품은 빼고 준다. 자기 프롬프트는 맞히나 마나다
	 */
	List<GamePromptCandidate> candidates(long excludedCreatorId);
}
