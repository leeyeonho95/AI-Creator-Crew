package com.ssafy.aicc.studio.application;

import java.time.Instant;

/**
 * 스튜디오에서 만든 그림 한 점(프론트 `StudioCreationSchema`).
 *
 * @param workId    생성 성공 시 만들어진 `artworks` 행의 id. <b>null 이 될 수 없다</b> —
 *                  화면 스키마가 {@code z.string()} 이라 null 이 섞이면 목록 전체가 깨진다
 * @param submitted 출품했는지. {@code artworks.hidden} 의 반대다 —
 *                  {@code StudioGeneratedArtworkAdapter} 가 생성 직후 숨기고, 출품이 그것을 푼다
 */
public record StudioCreationView(
		String workId,
		String mediumUrl,
		int width,
		int height,
		String prompt,
		String modelName,
		Instant createdAt,
		boolean submitted
) {
}
