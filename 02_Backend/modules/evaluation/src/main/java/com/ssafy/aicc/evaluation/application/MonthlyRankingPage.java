package com.ssafy.aicc.evaluation.application;

import java.util.List;

/**
 * 월별 랭킹 한 페이지. {@link RankingPage}에 집계 월과 진행 여부가 더 붙는다.
 *
 * <p>{@code ongoing}을 같이 내리는 이유는, 끝나지 않은 달의 순위로 자격을 말하면 내일 바뀌기
 * 때문이다. 배지와 멘토 자격은 <b>시즌이 봉인될 때</b> 확정되고, 진행 중인 달에는 배지가 없다.
 *
 * <p>{@code entered}와 {@code total}은 다른 수다. 20경기 문턱이 생기면서 <b>달 초가 통째로
 * 두 번째 경우</b>가 된다 — 작품 30개가 8경기씩 돌고 있는데 「이번 달에 겨룬 작품이 없습니다」가
 * 뜨면 사용자 눈에는 고장으로 보인다. 빈 화면 문구를 가르려면 두 수가 다 필요하다.
 * (2026-09-21 가상용님 요청)
 *
 * <p>문서 §14 의 「배지 10%의 분모는 참여 수가 아니라 랭킹 대상 수」도 이 두 수가 있어야
 * 화면에서 설명할 수 있다.
 *
 * @param month      집계 월. {@code YYYY-MM}
 * @param ongoing    그 달이 아직 진행 중인가 (KST 기준)
 * @param entered    그 달에 한 번이라도 겨룬 작품 수
 * @param nextCursor {@code hasNext}가 false면 null이다
 * @param total      그중 20경기를 채운 수. 곧 랭킹 대상 수다
 */
public record MonthlyRankingPage<T>(
		String month,
		boolean ongoing,
		long entered,
		List<T> items,
		String nextCursor,
		boolean hasNext,
		long total
) {

	public MonthlyRankingPage {
		items = items == null ? List.of() : List.copyOf(items);
	}
}
