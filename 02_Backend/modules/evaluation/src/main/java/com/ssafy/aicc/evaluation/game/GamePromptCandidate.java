package com.ssafy.aicc.evaluation.game;

import java.util.List;

/**
 * 프롬프트 게임에 낼 수 있는 작품 하나.
 *
 * <p><b>공개된 프롬프트만 온다.</b> 비공개나 판매용 프롬프트를 게임으로 흘리면 창작자가 공개를
 * 꺼리게 된다 — 이 조건은 조회하는 쪽(어댑터)이 건다.
 *
 * @param artworkId  작품
 * @param styleTagId 대표 화풍. 오답은 같은 화풍에서 고른다
 * @param prompt     지문 원문
 * @param tags       그 작품에 붙은 태그. 앞의 둘이 단서가 된다
 */
public record GamePromptCandidate(long artworkId, long styleTagId, String prompt, List<String> tags) {

	public GamePromptCandidate {
		if (prompt == null || prompt.isBlank()) {
			throw new IllegalArgumentException("prompt must not be blank");
		}
		tags = tags == null ? List.of() : List.copyOf(tags);
	}
}
