package com.ssafy.aicc.mentoring.dto;

import java.time.Instant;

import com.ssafy.aicc.mentoring.domain.MentoringThread;

/** 프론트 `MentorAskResultSchema` 그대로다. */
public record MentorAskResponse(
		String threadId,
		/** 예치된 토큰. 거절·72시간 초과 시 돌아온다 */
		int escrowed,
		Long balanceAfter,
		Instant expiresAt
) {

	public static MentorAskResponse from(MentoringThread thread, Long balanceAfter) {
		return new MentorAskResponse(
				String.valueOf(thread.getId()),
				thread.getPrice(),
				balanceAfter,
				thread.getExpiresAt());
	}
}
