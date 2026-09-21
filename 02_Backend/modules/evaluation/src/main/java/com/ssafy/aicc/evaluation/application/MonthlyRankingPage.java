package com.ssafy.aicc.evaluation.application;

import java.util.List;

/**
 * 월별 랭킹 한 페이지. {@link RankingPage}에 집계 월과 진행 여부가 더 붙는다.
 *
 * <p>{@code ongoing}을 같이 내리는 이유는, 끝나지 않은 달의 순위로 자격을 말하면 내일 바뀌기
 * 때문이다. 배지와 멘토 자격은 <b>시즌이 봉인될 때</b> 확정되고, 진행 중인 달에는 배지가 없다.
 *
 * @param month      집계 월. {@code YYYY-MM}
 * @param ongoing    그 달이 아직 진행 중인가 (KST 기준)
 * @param nextCursor {@code hasNext}가 false면 null이다
 * @param total      그 달 랭킹 대상 작품 수. 페이지와 무관한 전체 값이다
 */
public record MonthlyRankingPage<T>(
		String month,
		boolean ongoing,
		List<T> items,
		String nextCursor,
		boolean hasNext,
		long total
) {

	public MonthlyRankingPage {
		items = items == null ? List.of() : List.copyOf(items);
	}
}
