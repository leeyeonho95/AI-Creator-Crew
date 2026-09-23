package com.ssafy.aicc.admin.service;

import java.util.List;
import java.util.Optional;

/**
 * 화풍 운영 지표 조회(ADM-06).
 *
 * <p>모듈 경계를 넘는 집계라 JPA 로 짜지 않는다 - 태그·작품·투표·레이팅·AI 분석 잡이 각각
 * 다른 모듈에 있다({@link ReviewQueueQuery} · {@link AdminUserQuery} 와 같은 판단이다).
 */
public interface AdminStyleQuery {

	List<Row> findAll();

	/** 한 줄. 방금 켜고 끈 화풍을 돌려줄 때 쓴다. */
	Optional<Row> findOne(long styleId);

	/**
	 * @param avgRating 점수 단위. 1/1000 단위 저장값을 절단한 값이다
	 * @param accuracy  AI 분류 정확도 0~1. <b>분석 결과가 하나도 없으면 null 이다</b> -
	 *                  0 으로 내리면 화면이 「분류가 전부 틀렸다」로 읽고 빨갛게 칠한다
	 * @param appeals   분류 이의신청 수. <b>표가 없어 늘 0 이다</b>
	 */
	record Row(
			long styleId,
			String displayName,
			long works,
			long matches,
			long avgRating,
			Double accuracy,
			long appeals,
			boolean active
	) {
	}
}
