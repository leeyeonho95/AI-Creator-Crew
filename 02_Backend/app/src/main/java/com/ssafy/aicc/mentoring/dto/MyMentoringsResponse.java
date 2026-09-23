package com.ssafy.aicc.mentoring.dto;

import java.util.List;

/**
 * 내가 보낸 요청.
 *
 * <p><b>예치한 토큰이 어디 있는지</b>가 목록을 다시 볼 때마다 보여야 한다 — 그게 이 화면의
 * 존재 이유다. 상태가 곧 돈의 위치다.
 */
public record MyMentoringsResponse(List<Item> items) {

	public record Item(
			String threadId,
			String status,
			String mentorNickname,
			String styleId,
			int price,
			/** 끝난 건은 셀 남은 시간이 없다 */
			Long minutesLeft
	) {
	}
}
