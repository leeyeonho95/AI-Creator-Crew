package com.ssafy.aicc.admin.dto;

import java.util.List;

/**
 * {@code GET /api/admin/styles}. 프론트 {@code AdminStylesSchema} 와 1:1 이다.
 *
 * @param appeals 분류 이의신청. <b>표가 없어 늘 빈 목록이다</b> - 0 건인 것과 기능이 없는 것을
 *                화면에서 구별할 수는 없지만, 없는 값을 지어내는 것보다는 낫다
 */
public record AdminStylesResponse(List<AdminStyleStatResponse> styles, List<Object> appeals, List<String> unavailable) {

	/** @param unavailable 응답하지 않아 칸을 비운 조각(결정 #37). {@code EVALUATION} 이면 매치·평균 레이팅이 0 이다 */
	public static AdminStylesResponse of(List<AdminStyleStatResponse> styles, List<String> unavailable) {
		return new AdminStylesResponse(styles, List.of(), unavailable);
	}
}
