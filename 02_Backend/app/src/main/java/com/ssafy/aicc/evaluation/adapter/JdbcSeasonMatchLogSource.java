package com.ssafy.aicc.evaluation.adapter;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.SeasonMatchLogSource;

/**
 * {@link SeasonMatchLogSource}의 실제 구현.
 *
 * <p>이 쿼리 결과가 체인에 봉인될 머클루트의 원본이다. 한 건이라도 빠지거나 더 들어가면 루트가
 * 달라지고 봉인은 되돌릴 수 없다. 세 가지를 지킨다.
 *
 * <ol>
 *   <li>{@code result = 'SELECTED'} — `SKIPPED`는 `selected_artwork_id`가 NULL 이라 리프의
 *       `choice`(0|1)를 만들 수 없다. 넣으면 봉인된 `matchCount`가 실제와 달라진다
 *   <li>{@code EXTRACT(EPOCH ...)::bigint} — 리프가 uint64 로 해싱한다. 한쪽이 반올림하고 한쪽이
 *       버리면 리프가 달라지므로 <b>버림</b>으로 고정한다
 *   <li>{@code ORDER BY v.id} — 머클 리프 순서가 `match_id` 기준이다. 월별 랭킹이 쓰는
 *       `voted_at` 순서와 다르다(그쪽은 Elo 가 순서에 의존해서다)
 * </ol>
 *
 * <p>정규화(`work_a &lt; work_b` 재배치와 choice 뒤집기)는 <b>하지 않는다.</b> 체인 쪽
 * {@code merkle.js}의 {@code normalizeMatch} 한 곳에서만 한다 — 두 곳에서 하면 이중 반전이 난다.
 */
@Component
class JdbcSeasonMatchLogSource implements SeasonMatchLogSource {

	private static final String SQL = """
			SELECT v.id,
			       v.artwork_a_id,
			       v.artwork_b_id,
			       CASE WHEN v.selected_artwork_id = v.artwork_a_id THEN 0 ELSE 1 END AS choice,
			       EXTRACT(EPOCH FROM v.voted_at)::bigint AS voted_at_epoch
			  FROM votes v
			 WHERE v.style_tag_id = :styleTagId
			   AND v.result = 'SELECTED'
			   AND v.voted_at >= :from
			   AND v.voted_at < :to
			 ORDER BY v.id ASC
			""";

	private final JdbcClient jdbcClient;

	JdbcSeasonMatchLogSource(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<SeasonMatch> findMatches(long styleTagId, Instant from, Instant to) {
		return jdbcClient.sql(SQL)
				.param("styleTagId", styleTagId)
				.param("from", at(from))
				.param("to", at(to))
				.query((rs, rowNum) -> new SeasonMatch(
						rs.getLong("id"),
						rs.getLong("artwork_a_id"),
						rs.getLong("artwork_b_id"),
						rs.getInt("choice"),
						rs.getLong("voted_at_epoch")))
				.list();
	}

	/**
	 * pgjdbc 가 {@link Instant}의 SQL 타입을 추론하지 못해 그대로 넘기면 바인딩에서 터진다.
	 * `voted_at`이 `timestamptz`라 절대 시각만 같으면 어느 오프셋으로 보내도 같은 행이 걸린다.
	 */
	private static OffsetDateTime at(Instant instant) {
		return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
	}
}
