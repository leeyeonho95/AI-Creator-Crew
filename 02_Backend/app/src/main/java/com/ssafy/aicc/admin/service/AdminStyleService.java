package com.ssafy.aicc.admin.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.admin.dto.AdminStyleStatResponse;
import com.ssafy.aicc.admin.dto.AdminStylesResponse;
import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.repository.TagRepository;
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
	private final TagRepository tags;

	public AdminStyleService(AdminStyleQuery styleQuery, TagRepository tags) {
		this.styleQuery = styleQuery;
		this.tags = tags;
	}

	@Transactional(readOnly = true)
	public AdminStylesResponse list() {
		List<AdminStyleStatResponse> styles = styleQuery.findAll().stream()
				.map(AdminStyleStatResponse::from)
				.toList();
		return AdminStylesResponse.of(styles);
	}

	/**
	 * 화풍을 켜고 끈다.
	 *
	 * <p>비활성은 <b>새 작품이 그 화풍을 고르지 못하게 할 뿐</b>이다. 이미 그 화풍으로 출품된
	 * 작품과 쌓인 레이팅은 그대로 남는다 - 지난 집계를 고치지 않는다는 원칙이 여기에도 적용된다.
	 */
	@Transactional
	public AdminStyleStatResponse setActive(long styleId, boolean active) {
		Tag style = tags.findById(styleId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		// 해시태그나 AI 어휘 id 를 넣어도 이 경로에서는 「그런 화풍이 없다」가 맞다.
		// Tag 의 가드에만 맡기면 IllegalStateException 이 그대로 올라가 500 이 된다.
		if (style.getCategory() != TagCategory.STYLE) {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
		}
		style.changeStyleActive(active);
		// saveAndFlush 여야 한다. 아래는 JPA 가 아니라 raw SQL 이고, Hibernate 는 JPQL 앞에서만
		// 자동 flush 한다 - 그냥 save 하면 방금 바꾼 값을 이 조회가 못 본다.
		tags.saveAndFlush(style);

		return styleQuery.findOne(styleId)
				.map(AdminStyleStatResponse::from)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
	}
}
