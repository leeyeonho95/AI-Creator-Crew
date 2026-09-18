package com.ssafy.aicc.evaluation.application;

import java.util.List;

/**
 * 활성 STYLE 태그를 읽는 포트. evaluation 모듈은 `tags` 테이블을 직접 알지 못하므로 app이 구현한다.
 * artwork 모듈의 `/api/styles`와 같은 테이블을 보지만 그쪽은 작품 수 집계가 목적이라 공유하지 않는다.
 */
public interface StyleCatalog {

	/** `category = 'STYLE'`, `active = true`인 태그를 `sort_order, id` 순으로. */
	List<Style> activeStyles();

	/** 투표를 시작할 수 있는 스타일인지. 비활성이거나 없으면 false다. */
	boolean isActiveStyle(long styleTagId);

	/**
	 * 스타일 태그 하나.
	 *
	 * @param tagId `tags.id`. API의 `styleId`가 이 값이다
	 */
	record Style(long tagId, String code, String displayName) {

		public Style {
			if (tagId <= 0) {
				throw new IllegalArgumentException("tagId must be positive");
			}
		}
	}
}
