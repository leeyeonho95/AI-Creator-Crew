package com.ssafy.aicc.evaluation.adapter;

import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.MonthlyMatch;
import com.ssafy.aicc.evaluation.application.MonthlyMatchSource;

/**
 * {@link MonthlyMatchSource}의 실제 구현.
 *
 * <p>집계하지 않고 경기를 그대로 읽는다. 월별 레이팅은 Elo 재생으로 내는데 Elo는 순서에 의존하므로
 * {@code count(*)} 같은 집계 함수로는 낼 수 없다.
 *
 * <p><b>정렬을 빼면 안 된다.</b> `voted_at ASC, id ASC`가 체인 검증 도구와 같은 순서이고, 그 순서로
 * 계산한 결과가 `rankingHash`로 봉인돼 있다. 순서가 달라지면 화면과 체인이 다른 작품에 배지를 준다.
 *
 * <p>`voted_at`이 `timestamptz`라 경계는 {@link Instant} 그대로 넘긴다. KST 달 경계 계산은
 * 서비스가 하고 여기서는 시간대를 다루지 않는다 — 시간대 규칙을 SQL에 흩뿌리지 않는다.
 *
 * <p>인덱스는 `(style_tag_id, voted_at)` 조합이 아직 없다. 지금 데이터 양에서는 문제가 없어
 * 실측 전에 추가하지 않는다. 느려지면 그때 마이그레이션을 하나 더 만든다.
 */
@Component
class JdbcMonthlyMatchSource implements MonthlyMatchSource {

	/**
	 * `SKIPPED`는 빼야 한다. 선택이 없으므로 경기가 아니고, 넣으면 경기 수가 부풀어 K 계수가
	 * 일찍 떨어진다. `result = 'SELECTED'`면 `selected_artwork_id`가 NOT NULL임이 DB 제약으로
	 * 보장된다(`ck_votes_selection`).
	 */
	private static final String MATCHES_SQL = """
			SELECT v.artwork_a_id, v.artwork_b_id, v.selected_artwork_id
			  FROM votes v
			 WHERE v.style_tag_id = :styleTagId
			   AND v.result = 'SELECTED'
			   AND v.voted_at >= :from
			   AND v.voted_at < :to
			 ORDER BY v.voted_at ASC, v.id ASC
			""";

	private final JdbcClient jdbcClient;

	JdbcMonthlyMatchSource(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<MonthlyMatch> findMatches(long styleTagId, Instant from, Instant to) {
		return jdbcClient.sql(MATCHES_SQL)
				.param("styleTagId", styleTagId)
				.param("from", from)
				.param("to", to)
				.query((rs, rowNum) -> new MonthlyMatch(
						rs.getLong("artwork_a_id"),
						rs.getLong("artwork_b_id"),
						rs.getLong("selected_artwork_id")))
				.list();
	}
}
