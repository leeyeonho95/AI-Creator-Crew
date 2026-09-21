package com.ssafy.aicc.studio.dto;

import java.time.Instant;

import com.ssafy.aicc.studio.application.StudioCreationView;

/**
 * 프론트 `StudioCreationSchema` 그대로다. 칸을 더하거나 이름을 바꾸면 zod 가 거른다.
 *
 * <p>응답은 <b>배열 하나</b>로 나간다(`StudioCreationListSchema = z.array(...)`).
 * 목록 API 의 커서 규약(`items/nextCursor/hasNext/total`)을 따르지 않는 유일한 자리라
 * 여기 적어 둔다 — 화면이 한 번에 다 받아 필터만 거는 구조다.
 */
public record StudioCreationResponse(
		String workId,
		String mediumUrl,
		int width,
		int height,
		String prompt,
		String modelName,
		Instant createdAt,
		boolean submitted
) {

	public static StudioCreationResponse from(StudioCreationView view) {
		return new StudioCreationResponse(
				view.workId(),
				view.mediumUrl(),
				view.width(),
				view.height(),
				view.prompt(),
				view.modelName(),
				view.createdAt(),
				view.submitted());
	}
}
