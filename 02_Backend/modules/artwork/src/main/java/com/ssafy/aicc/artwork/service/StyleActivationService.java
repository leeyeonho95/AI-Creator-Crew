package com.ssafy.aicc.artwork.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.repository.TagRepository;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 화풍을 켜고 끈다 — Artwork 소유 쓰기(MSA 3c, 상위 설계 §9 단계 3 "관리자 화풍 활성화는 Artwork 소유 쓰기로").
 * 관리자 화면(app Admin)은 이 서비스만 부르고 태그 표·엔티티를 직접 만지지 않는다.
 *
 * <p>비활성은 <b>새 작품이 그 화풍을 고르지 못하게 할 뿐</b>이다. 이미 그 화풍으로 출품된 작품과 쌓인 레이팅은
 * 그대로 남는다.
 */
@Service
public class StyleActivationService {

	private final TagRepository tags;

	StyleActivationService(TagRepository tags) {
		this.tags = tags;
	}

	/**
	 * @throws BusinessException 화풍이 아니면(없는 id, 해시태그·AI 어휘 id) 404
	 */
	@Transactional
	public void setActive(long styleId, boolean active) {
		Tag style = tags.findById(styleId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		// 해시태그나 AI 어휘 id 를 넣어도 이 경로에서는 「그런 화풍이 없다」가 맞다.
		// Tag 의 가드에만 맡기면 IllegalStateException 이 그대로 올라가 500 이 된다.
		if (style.getCategory() != TagCategory.STYLE) {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
		}
		style.changeStyleActive(active);
		// saveAndFlush 여야 한다. 부른 쪽이 같은 트랜잭션에서 raw SQL 로 다시 읽는데, Hibernate 는 JPQL 앞에서만
		// 자동 flush 한다 — 그냥 save 하면 방금 바꾼 값을 그 조회가 못 본다.
		tags.saveAndFlush(style);
	}
}
