package com.ssafy.aicc.studio.dto;

import java.util.List;

import com.ssafy.aicc.studio.application.StudioModelView;

/**
 * `GET /api/studio/models` 한 줄. 필드 이름과 개수가 프론트 계약(`schema.ts`
 * `StudioModelSchema`)과 정확히 같아야 한다 — 다르면 zod 파싱이 실패해 스튜디오 화면이 뜨지 않는다.
 *
 * @param aspects     이 모델이 지원하는 비율. 지원하지 않는 조합을 고르면 생성이 실패한다
 * @param resolutions 지원 해상도. 2048 은 AI 서버가 아직 열지 않아 시드에 없다
 */
public record StudioModelResponse(
		String id,
		String name,
		int priceToken,
		int sortOrder,
		boolean isActive,
		List<String> aspects,
		List<Integer> resolutions,
		/**
		 * 기준 그림을 받아 고칠 수 있는 모델인가.
		 *
		 * <p>없으면 화면이 모든 모델을 「못 고친다」로 읽어(기본 false), AI 가이드를 켜도
		 * 모델이 안 바뀌고 고쳐가기가 기준 그림을 안 보낸다.
		 */
		boolean canEdit
) {

	public static StudioModelResponse from(StudioModelView view) {
		return new StudioModelResponse(
				view.id(),
				view.name(),
				view.priceToken(),
				view.sortOrder(),
				view.active(),
				view.aspects(),
				view.resolutions(),
				view.canEdit());
	}
}
