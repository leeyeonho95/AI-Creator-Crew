package com.ssafy.aicc.studio.application;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.studio.repository.StudioModelRepository;

/**
 * 고를 수 있는 모델 목록(`docs/features/studio-image-generation.md` 1절 ④).
 *
 * <p>GPU 서버 없이 검증되는 첫 단계다. 프론트가 목을 실서버로 바꾸는 시작점이기도 하다.
 */
@Service
public class StudioModelQueryService {

	private final StudioModelRepository modelRepository;

	public StudioModelQueryService(StudioModelRepository modelRepository) {
		this.modelRepository = modelRepository;
	}

	/** 활성 모델만 `sortOrder` 순으로. 비활성은 화면 선택지에서 사라진다. */
	@Transactional(readOnly = true)
	public List<StudioModelView> activeModels() {
		return modelRepository.findAllByActiveTrueOrderBySortOrderAscIdAsc().stream()
				.map(StudioModelView::from)
				.toList();
	}
}
