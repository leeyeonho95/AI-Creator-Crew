package com.ssafy.aicc.mentoring.dto;

import java.time.Instant;
import java.util.List;

/** 멘토 프로필(프론트 `MentorProfileSchema`). */
public record MentorProfileResponse(
		String userId,
		String handle,
		String nickname,
		String profileImage,
		/**
		 * 예치를 걸 상대. <b>화면이 이 주소로 트랜잭션을 보낸다</b> —
		 * {@code MentoringEscrow.request(mentor, styleId)} 의 첫 인자다.
		 *
		 * <p>공개해도 되는 값이다. 체인에 이미 다 드러나 있고, 이게 없으면 예치 자체를
		 * 만들 수 없다. 지갑을 안 연결한 멘토는 null 이고 화면이 요청 버튼을 막는다.
		 */
		String walletAddress,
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

	public record BestWork(String workId, String title, String thumbUrl, String styleId, long rating) {
	}

	public record AnswerPreview(
			String threadId, String styleId, String question, String excerpt,
			Boolean helpful, Instant at) {
	}
}
