package com.ssafy.aicc.evaluation.pairing;

import java.util.List;

/**
 * 스타일별 추첨 후보를 제공하는 포트. evaluation 모듈은 artwork 테이블을 직접 알지 못하므로
 * app이 native query 어댑터로 구현한다. local 검증 페이지는 가짜 후보 구현을 쓴다.
 *
 * <p>구현체는 {@code status = ACTIVE}, {@code hidden = false}, 대표 스타일이 일치하는 작품만 돌려준다.
 * 본인 작품 제외와 세션 내 중복 제외는 {@link PairDrawer}가 맡는다.
 */
public interface PairCandidateSource {

	List<PairCandidate> candidates(long styleTagId);
}
