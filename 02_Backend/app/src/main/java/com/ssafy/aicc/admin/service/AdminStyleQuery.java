package com.ssafy.aicc.admin.service;

import java.util.List;
import java.util.Optional;

/**
 * 화풍 운영 지표 조회(ADM-06).
 *
 * <p>화풍·작품·AI 분석은 Artwork, 매치·레이팅은 Evaluation 소유라 각 주인이 준 조각을 모은다(결정 #37 §3.3). Artwork 가
 * 응답하지 않으면 503 이고, Evaluation 이 빠지면 매치·평균 레이팅을 0 으로 두고 {@link Styles#unavailable()} 에 적는다.
 */
public interface AdminStyleQuery {

	Styles findAll();

	record Styles(List<Row> rows, List<String> unavailable) {
	}

	/** 한 줄. 방금 켜고 끈 화풍을 돌려줄 때 쓴다. */
	/** 한 줄. Evaluation 조각이 빠졌으면 {@link Styles#unavailable()} 에 적는다 */
	Optional<Styles> findOne(long styleId);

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
			Long matches,
			Long avgRating,
			Double accuracy,
			long appeals,
			boolean active
	) {
	}
}
