package com.ssafy.aicc.studio.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.repository.Repository;

import com.ssafy.aicc.studio.domain.StudioModel;

/**
 * 조회 전용이다. {@code JpaRepository} 를 쓰면 쓰기 경로가 없는 표에 {@code save}·{@code delete} 가
 * 공개로 딸려 온다. 갱신은 SQL 로 한다({@link StudioModel} 주석).
 */
public interface StudioModelRepository extends Repository<StudioModel, String> {

	/** 화면에 내려보낼 목록. 비활성 모델은 선택지에서 사라진다(운영 레버). */
	List<StudioModel> findAllByActiveTrueOrderBySortOrderAscIdAsc();

	/** 생성 요청이 고른 모델. 비활성 여부는 부르는 쪽이 판단한다. */
	Optional<StudioModel> findById(String id);
}
