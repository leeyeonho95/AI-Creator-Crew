package com.ssafy.aicc.mentoring.dto;

import java.time.Instant;
import java.util.List;

/** 받은 요청함(프론트 `MentorInboxSchema`). */
public record MentorInboxResponse(
		List<Item> items,
		/** 오늘 받은 수 / 하루 한도 */
		long todayCount,
		int dailyLimit,
		double responseRate
) {

	public record Item(
			String threadId,
			String status,
			Asker asker,
			String styleId,
			String question,
			Work work,
			int price,
			Instant askedAt,
			/** 남은 시간(분). 지나면 자동 반환이라 멘토가 알아야 한다 */
			long minutesLeft,
			/** 거절 서명에 쓴다. {@code decline(id)} 는 멘토 본인만 부를 수 있다 */
			String escrowRequestId
	) {
	}

	public record Asker(String handle, String nickname) {
	}

	public record Work(String workId, String thumbUrl) {
	}
}
