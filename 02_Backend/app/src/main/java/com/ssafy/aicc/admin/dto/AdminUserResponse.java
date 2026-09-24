package com.ssafy.aicc.admin.dto;

import java.util.List;

import java.time.OffsetDateTime;

import com.ssafy.aicc.identity.domain.UserSanctionStatus;
import com.ssafy.aicc.admin.service.AdminUserQuery;

/**
 * 유저 한 줄. 프론트 {@code AdminUserSchema} 와 1:1 이다(SC-31).
 *
 * @param goldPassRate 0~1. <b>null 은 「골드 쌍을 아직 못 만났다」는 뜻이다.</b> 화면도 그때
 *                     통과율 칸을 비워 둔다 - 0 으로 내리면 어뷰징으로 보인다
 * @param secPerPair   쌍당 평균 초. 응답 시간 기록이 없으면 null 이다
 * @param note         판정 근거. 제재 이력이 없으면 null 이다
 */
public record AdminUserResponse(
		String handle,
		String nickname,
		OffsetDateTime joinedAt,
		Long works,
		Long votes,
		Double goldPassRate,
		Double secPerPair,
		UserSanctionStatus status,
		String note,
		/** 응답하지 않아 비운 조각(결정 #37) — ARTWORK 면 works 가, EVALUATION 이면 votes·통과율·쌍당 초가 null 이다 */
		List<String> unavailable
) {

	public static AdminUserResponse from(AdminUserQuery.Row row, List<String> unavailable) {
		return new AdminUserResponse(
				row.handle(),
				row.nickname(),
				row.joinedAt(),
				row.works(),
				row.votes(),
				row.goldPassRate(),
				row.secPerPair(),
				row.status(),
				row.note(),
				unavailable);
	}
}
