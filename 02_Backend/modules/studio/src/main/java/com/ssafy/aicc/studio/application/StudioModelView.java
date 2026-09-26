package com.ssafy.aicc.studio.application;

import java.util.List;

import com.ssafy.aicc.studio.domain.StudioModel;

/**
 * 모델 목록 한 줄. 프론트 계약(`schema.ts` `StudioModelSchema`)이 받는 여덟 필드다.
 *
 * <p>체크포인트 경로·스텝 범위 같은 엔진 세부는 담지 않는다. AI 서버가 들고 있고 나갈 이유가 없다.
 */
public record StudioModelView(
		String id,
		String name,
		int priceToken,
		int sortOrder,
		boolean active,
		List<String> aspects,
		List<Integer> resolutions,
		/** 기준 그림에서 고칠 수 있는가. 가이드가 모델을 고정하는 근거다 */
		boolean canEdit
) {

	static StudioModelView from(StudioModel model) {
		return new StudioModelView(
				model.getId(),
				model.getDisplayName(),
				model.getPriceToken(),
				model.getSortOrder(),
				model.isActive(),
				List.of(model.getAspects()),
				List.of(model.getResolutions()),
				model.isCanEdit());
	}
}
