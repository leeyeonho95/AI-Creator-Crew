package com.ssafy.aicc.evaluation.pairing;

import java.util.List;
import java.util.Map;

/**
 * 스타일별 추첨 후보를 제공하는 포트. evaluation 모듈은 artwork 테이블을 직접 알지 못하므로
 * app이 native query 어댑터로 구현한다. local 검증 페이지는 가짜 후보 구현을 쓴다.
 *
 * <p>구현체는 {@code status = ACTIVE}, {@code hidden = false}, 대표 스타일이 일치하는 작품만 돌려준다.
 * 본인 작품 제외와 세션 내 중복 제외는 {@link PairDrawer}가 맡는다.
 */
public interface PairCandidateSource {

	List<PairCandidate> candidates(long styleTagId);

	/**
	 * 스타일별 후보 수. 스타일 선택 화면(`availability`)이 활성 스타일 8종을 한 번에 물어보므로
	 * 목록을 8번 읽는 대신 집계 한 번으로 답한다. 모드 필터는 적용하지 않는다.
	 *
	 * @param excludedCreatorId 이 사용자의 작품은 세지 않는다. 본인 작품은 후보가 아니다
	 * @return 후보가 1개 이상인 스타일만 담는다. 없는 스타일은 키가 없다
	 */
	Map<Long, Integer> candidateCounts(long excludedCreatorId);
}
