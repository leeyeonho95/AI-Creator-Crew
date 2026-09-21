package com.ssafy.aicc.evaluation.application;

import java.time.Instant;
import java.util.List;

/**
 * 그 달 경기를 읽어오는 포트. `votes`를 읽어야 하므로 app이 구현한다.
 *
 * <p>월별 랭킹은 저장된 레이팅을 읽는 것이 아니라 경기를 다시 재생해서 낸다. 그래서 이 포트가
 * 주는 것은 집계값이 아니라 <b>경기 목록 그대로</b>다.
 */
public interface MonthlyMatchSource {

	/**
	 * 한 스타일의 {@code [from, to)} 구간 경기를 <b>`voted_at` 오름차순, 같으면 `id` 오름차순</b>으로.
	 *
	 * <p><b>순서가 결과를 바꾼다.</b> Elo는 비가환이라 같은 경기라도 순서가 다르면 값이 달라지고,
	 * 그러면 체인에 봉인된 `rankingHash`와 어긋난다. 정렬을 빼거나 바꾸면 안 된다.
	 *
	 * <p>{@code result = 'SKIPPED'}는 넣지 않는다. 선택이 없으므로 경기가 아니고, 넣으면 경기 수가
	 * 부풀어 K 계수가 일찍 떨어진다.
	 *
	 * @param from 포함하는 시작 시각
	 * @param to   포함하지 않는 끝 시각
	 */
	List<MonthlyMatch> findMatches(long styleTagId, Instant from, Instant to);
}
