package com.ssafy.aicc.mentoring.dto;

import java.time.Instant;
import java.util.List;

/**
 * 대화 한 건(프론트 `MentoringThreadSchema`).
 *
 * <p>칸을 하나라도 빠뜨리면 zod 가 응답 전체를 버린다 — 이 스키마에 {@code .optional()} 이 없다.
 */
public record MentoringThreadResponse(
		String threadId,
		String status,
		/** 내가 어느 쪽인가. 화면이 통째로 갈린다 */
		String myRole,
		Party mentor,
		Party asker,
		String styleId,
		String question,
		Work work,
		int price,
		Instant askedAt,
		Answer answer,
		Boolean helpful,
		boolean archived,
		ArchiveShare archiveShare,
		Long minutesLeft,
		/**
		 * 컨트랙트가 발급한 예치 번호.
		 *
		 * <p><b>멘토가 거절할 때 필요하다</b> — {@code decline(id)} 를 멘토 본인이 서명해야
		 * 하므로 화면이 이 번호를 알아야 한다. 요청자에게는 쓸 일이 없지만 숨길 값도 아니다.
		 */
		String escrowRequestId
) {

	public record Party(String userId, String handle, String nickname) {
	}

	public record Work(String workId, String thumbUrl, int width, int height) {
	}

	public record Answer(String text, List<AnswerImage> images, Instant at) {
	}

	public record AnswerImage(String url, String caption) {
	}

	/** 퍼센트다. 화면이 「멘토 70% · 나 30%」로 그대로 찍는다 */
	public record ArchiveShare(int mentor, int asker) {
	}
}
