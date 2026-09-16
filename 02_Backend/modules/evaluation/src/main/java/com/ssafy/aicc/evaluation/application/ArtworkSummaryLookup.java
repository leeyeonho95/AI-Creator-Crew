package com.ssafy.aicc.evaluation.application;

import java.util.Collection;
import java.util.Map;

/**
 * 작품 ID 목록으로 공개 요약을 조회하는 포트. evaluation 모듈은 artwork 테이블과 Storage를 직접 알지 못하므로
 * app이 JdbcClient와 artwork 모듈의 이미지 URL 발급기로 구현한다.
 *
 * <p>{@code mediumUrl}은 수명이 짧은 Presigned URL이라 저장하지 않고 응답을 만들 때마다 새로 조회한다.
 */
public interface ArtworkSummaryLookup {

	/** 공개 상태(ACTIVE, 비숨김)가 아닌 작품은 결과에 없다. */
	Map<Long, ArtworkSummary> findByIds(Collection<Long> artworkIds);
}
