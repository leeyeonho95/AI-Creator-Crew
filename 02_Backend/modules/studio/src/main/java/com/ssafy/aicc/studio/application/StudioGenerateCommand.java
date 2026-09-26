package com.ssafy.aicc.studio.application;

/**
 * `POST /api/studio/generate` 요청 본문(프론트 `GenerateInput`).
 *
 * <p>치수·스텝·cfg는 받지 않는다. `modelId`·`aspect`·`resolution` 만 주면 AI 서버의
 * 레지스트리가 정한다 — 표가 두 곳에 있으면 한쪽만 고쳤을 때 티가 안 난다.
 */
public record StudioGenerateCommand(
		long userId,
		String modelId,
		String prompt,
		String negative,
		String aspect,
		int resolution,
		/** 화면이 준 재현용 시드. null 이면 워커가 무작위로 고른다. */
		Long seed,
		/** 기준 그림으로 쓸 내 작품 id. 고쳐가기에서만 온다. 비어 있으면 새로 그린다 */
		String baseWorkId
) {
}
