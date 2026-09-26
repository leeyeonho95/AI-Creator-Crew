package com.ssafy.aicc.admin.dto;

import java.util.List;

import com.ssafy.aicc.admin.service.AdminStyleQuery;

/**
 * 화풍 한 줄. 프론트 {@code AdminStyleStatSchema} 와 1:1 이다(SC-32).
 *
 * @param accuracy AI 분류 정확도 0~1. <b>null 은 「분석 결과가 없다」는 뜻이다.</b>
 *                 화면이 0.85 미만을 빨갛게 칠하므로 0 을 내리면 분류가 망가진 것처럼 보인다
 * @param appeals  분류 이의신청 수. 표가 없어 늘 0 이다
 * @param matches  Evaluation 조각이 응답하지 않았으면 null
 * @param avgRating Evaluation 조각이 응답하지 않았으면 null
 */
public record AdminStyleStatResponse(
		String styleId,
		String displayName,
		long works,
		Long matches,
		Long avgRating,
		Double accuracy,
		long appeals,
		boolean isActive,
		/** 응답하지 않아 비운 조각(결정 #37). EVALUATION 이면 matches·avgRating 이 null 이다 */
		List<String> unavailable
) {

	public static AdminStyleStatResponse from(AdminStyleQuery.Row row, List<String> unavailable) {
		return new AdminStyleStatResponse(
				String.valueOf(row.styleId()),
				row.displayName(),
				row.works(),
				row.matches(),
				row.avgRating(),
				row.accuracy(),
				row.appeals(),
				row.active(),
				unavailable);
	}
}
