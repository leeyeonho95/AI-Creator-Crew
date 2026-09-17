package com.ssafy.aicc.evaluation.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.evaluation.domain.RatingHistory;

/**
 * Vote별 Rating 적용 이력. 조회 메서드는 실제로 읽는 화면(작품 분석, 시즌 재계산)이 생길 때 추가한다.
 */
public interface RatingHistoryRepository extends JpaRepository<RatingHistory, Long> {
}
