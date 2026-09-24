package com.ssafy.aicc.admin.service;

import java.util.List;

import org.springframework.stereotype.Service;

import com.ssafy.aicc.admin.dto.AdminStyleStatResponse;
import com.ssafy.aicc.admin.dto.AdminStylesResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 관리자 화풍 관리(SC-32 · ADM-06).
 *
 * <p>이 화면이 보는 것은 <b>AI 분류가 흔들리는지</b>다. 분류가 나빠지면 레이팅이 엉뚱한 화풍에
 * 쌓이고, 그러면 화풍별 순위가 통째로 의미를 잃는다.
 *
 * <p><b>화풍 추가는 만들지 않았다.</b> 화풍 id 는 온체인 시즌 키에 uint8 로 박히고
 * ({@code keccak256("SEASON", styleId, seasonNo)}) ML 어휘·CLIP 프롬프트가 같이 따라와야 한다.
 * 화면 버튼 하나로 정할 일이 아니다 - 프론트의 {@code useAddStyle} 은 그래서 404 를 받는다.
 */
@Service
public class AdminStyleService {

	private final AdminStyleQuery styleQuery;
	/** 태그는 Artwork 소유다. 표·엔티티를 직접 만지지 않고 Artwork 에 맡긴다(MSA 3c, MSA 스택에서는 내부 API — 결정 #37) */
	private final AdminSources sources;

	public AdminStyleService(AdminStyleQuery styleQuery, AdminSources sources) {
		this.styleQuery = styleQuery;
		this.sources = sources;
	}

	// 트랜잭션을 걸지 않는다. 조각을 주인 서비스에서 받는다(결정 #37)
	public AdminStylesResponse list() {
		AdminStyleQuery.Styles styles = styleQuery.findAll();
		List<AdminStyleStatResponse> rows = styles.rows().stream()
				.map(row -> AdminStyleStatResponse.from(row, styles.unavailable()))
				.toList();
		return AdminStylesResponse.of(rows, styles.unavailable());
	}

	/**
	 * 화풍을 켜고 끈다.
	 *
	 * <p>비활성은 <b>새 작품이 그 화풍을 고르지 못하게 할 뿐</b>이다. 이미 그 화풍으로 출품된
	 * 작품과 쌓인 레이팅은 그대로 남는다 - 지난 집계를 고치지 않는다는 원칙이 여기에도 적용된다.
	 */
	public AdminStyleStatResponse setActive(long styleId, boolean active) {
		sources.setStyleActive(styleId, active);

		return styleQuery.findOne(styleId)
				.map(one -> AdminStyleStatResponse.from(one.rows().getFirst(), one.unavailable()))
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
	}
}
