package com.ssafy.aicc.mentoring.dto;

import java.time.Instant;
import java.util.List;

/** 멘토 프로필(프론트 `MentorProfileSchema`). */
public record MentorProfileResponse(
		String userId,
		String handle,
		String nickname,
		String profileImage,
		int price,
		double responseRate,
		Double responseHours,
		long answered,
		/** 자격 근거. 화풍별로 한 줄씩. **숫자로 보여준다** — 「고수입니다」는 아무 말도 아니다 */
		List<Credential> credentials,
		int badgeWindow,
		int badgesRequired,
		List<BestWork> bestWorks,
		List<AnswerPreview> answers,
		boolean acceptingToday
) {

	public record Credential(String styleId, String tier, long works, long badges, long score) {
	}

	public record BestWork(String workId, String thumbUrl, String styleId, long rating) {
	}

	public record AnswerPreview(
			String threadId, String styleId, String question, String excerpt,
			Boolean helpful, Instant at) {
	}
}
