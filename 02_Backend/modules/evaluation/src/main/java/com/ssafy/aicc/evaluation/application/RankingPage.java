package com.ssafy.aicc.evaluation.application;

import java.util.List;

/**
 * 랭킹 한 페이지. HTTP 표현은 app의 `CursorPageResponse`가 맡는다.
 *
 * @param nextCursor {@code hasNext}가 false면 null이다
 * @param total      자격 작품 수. 페이지와 무관한 전체 값이다
 */
public record RankingPage<T>(List<T> items, String nextCursor, boolean hasNext, long total) {

	public RankingPage {
		items = items == null ? List.of() : List.copyOf(items);
	}
}
