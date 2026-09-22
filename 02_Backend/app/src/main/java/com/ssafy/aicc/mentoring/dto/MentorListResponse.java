package com.ssafy.aicc.mentoring.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;

/** 멘토 찾기(프론트 `MentorListSchema`). */
public record MentorListResponse(
		/** 추천을 목록과 나눠서 내려준다. 섞으면 왜 위에 있는지가 안 보인다 */
		List<Card> recommended,
		List<Card> items,
		int total
) {

	public record Card(
			String userId,
			String handle,
			String nickname,
			String profileImage,
			String topTier,
			/** 가르치는 화풍. 자격이 있는 것만 */
			List<String> styleIds,
			int price,
			/** 0~1. 거절은 미응답이 아니다 */
			double responseRate,
			Double responseHours,
			long answered,
			List<Work> works,
			/** 오늘 더 받을 수 있나. **목록에서 제일 먼저 읽히는 값이다** */
			boolean acceptingToday,
			/** 추천 이유. 내 투표 기록에서 나온다. 없으면 null */
			Long pickedByMe,
			/** 정렬에만 쓴다. 화면 스키마에 없는 칸이라 내보내지 않는다 */
			@JsonIgnore long topScore
	) {
	}

	public record Work(String workId, String thumbUrl) {
	}
}
