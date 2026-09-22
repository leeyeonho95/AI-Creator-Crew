package com.ssafy.aicc.evaluation.application;

import java.time.Instant;
import java.util.List;

/**
 * 시즌 경기 로그를 통째로 읽는 포트(`-223` ②).
 *
 * <p>{@link MonthlyMatchSource}와 나눠 둔 이유는 <b>쓰는 곳이 다르기 때문</b>이다. 그쪽은 화면에
 * 순위를 내려고 읽고, 여기는 <b>봉인과 검증</b>에 쓸 원본을 그대로 내보내려고 읽는다. 그래서
 * {@code voteId}와 {@code votedAt}까지 필요하다 — 머클 리프가 그 값으로 만들어진다.
 *
 * <p>이 데이터가 체인에 봉인될 머클루트의 원본이다. 한 건이라도 빠지거나 더 들어가면 루트가
 * 달라지고, 봉인은 되돌릴 수 없다.
 */
public interface SeasonMatchLogSource {

	/**
	 * 한 스타일의 {@code [from, to)} 구간 경기 전체.
	 *
	 * <p>정렬은 {@code votes.id} 오름차순이다. 머클 리프 순서가 `match_id` 기준이라 그렇게 맞춘다
	 * (월별 랭킹이 쓰는 `voted_at` 순서와 다르다 — 그쪽은 Elo 가 순서에 의존해서다).
	 *
	 * <p>{@code result = 'SKIPPED'}는 넣지 않는다. 선택이 없어 리프의 {@code choice}(0|1)를 만들 수
	 * 없고, 넣으면 봉인된 `matchCount`가 실제와 달라진다.
	 *
	 * @param from 포함하는 시작 시각
	 * @param to   포함하지 않는 끝 시각
	 */
	List<SeasonMatch> findMatches(long styleTagId, Instant from, Instant to);

	/**
	 * 봉인용 경기 한 건. CSV 한 줄과 1:1로 대응한다.
	 *
	 * <p><b>정규화하지 않은 값이다.</b> `work_a &lt; work_b` 재배치와 choice 뒤집기는 체인 쪽
	 * {@code merkle.js}의 {@code normalizeMatch} 한 곳에서만 한다. 두 곳에서 하면 한쪽만 고쳤을 때
	 * 이중 반전이 나고, 그 어긋남은 루트 불일치로만 드러나서 원인을 찾기 어렵다.
	 *
	 * @param votedAtEpochSecond epoch 초. 리프가 uint64로 해싱하므로 <b>버림</b>이어야 한다
	 */
	record SeasonMatch(
			long matchId,
			long workA,
			long workB,
			int choice,
			long votedAtEpochSecond
	) {

		public SeasonMatch {
			if (choice != 0 && choice != 1) {
				throw new IllegalArgumentException("choice must be 0 or 1");
			}
			if (workA == workB) {
				throw new IllegalArgumentException("workA and workB must differ");
			}
		}
	}
}
