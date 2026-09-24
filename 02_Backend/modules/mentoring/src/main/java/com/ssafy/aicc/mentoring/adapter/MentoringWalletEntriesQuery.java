package com.ssafy.aicc.mentoring.adapter;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.WalletEntrySlice;
import com.ssafy.aicc.common.composition.WalletEntrySlice.Entry;

/**
 * 토큰 내역의 멘토링 몫(결정 #37). 멘토링은 app 소유라 같은 프로세스에서 읽는다.
 *
 * <ul>
 *   <li><b>MENTORING_PAY</b> — 요청자 예치. {@code price} 만큼 음수다. <b>{@code DECLINED}·{@code EXPIRED} 는 싣지 않는다</b> —
 *       토큰이 돌아오므로 「쓴 것」만 남기면 목록 합계가 잔액과 어긋난다
 *   <li><b>MENTORING_EARN</b> — 멘토 수입. <b>답변이 끝난 것만 센다</b> — 컨트랙트가 {@code release()} 로 넘길 때 확정된다.
 *       지급 해시가 아직 없으면 null 이다(msa-assumed-decisions #4)
 * </ul>
 */
@Component
public class MentoringWalletEntriesQuery {

	public static final Set<String> REASONS = Set.of("MENTORING_PAY", "MENTORING_EARN");

	/*
	 * answered_at 에 COALESCE 를 건다. 상태와 시각을 함께 강제하는 제약이 없어서 ANSWERED 인데 시각이 비어 있으면
	 * 정렬 키가 null 이 된다. asked_at 은 NOT NULL 이다(V22).
	 */
	private static final String ENTRIES = """
			WITH entries AS (
			    SELECT 'mentoring-pay-' || thread.id AS entry_id, 'MENTORING_PAY' AS reason,
			           -CAST(thread.price AS bigint) AS amount, thread.asked_at AS at,
			           thread.escrow_tx_hash AS tx_hash
			      FROM mentoring_threads thread
			     WHERE thread.asker_id = :userId
			       AND thread.status NOT IN ('DECLINED', 'EXPIRED')
			    UNION ALL
			    SELECT 'mentoring-earn-' || thread.id, 'MENTORING_EARN', CAST(thread.price AS bigint),
			           COALESCE(thread.answered_at, thread.asked_at), thread.settle_tx_hash
			      FROM mentoring_threads thread
			     WHERE thread.mentor_id = :userId
			       AND thread.status = 'ANSWERED'
			)
			""";

	private final JdbcClient jdbc;

	MentoringWalletEntriesQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public WalletEntrySlice find(long userId, String reason, int limit) {
		long[] totals = jdbc.sql(ENTRIES + """
				SELECT COALESCE(SUM(amount) FILTER (WHERE amount > 0), 0) AS earned,
				       COALESCE(-SUM(amount) FILTER (WHERE amount < 0), 0) AS spent,
				       COUNT(*) FILTER (WHERE CAST(:reason AS varchar) IS NULL
				                        OR reason = CAST(:reason AS varchar)) AS total
				  FROM entries
				""").param("userId", userId).param("reason", reason)
				.query((rs, row) -> new long[] {rs.getLong("earned"), rs.getLong("spent"), rs.getLong("total")})
				.single();
		List<Entry> entries = jdbc.sql(ENTRIES + """
				SELECT entry_id, reason, amount, at, tx_hash
				  FROM entries
				 WHERE CAST(:reason AS varchar) IS NULL OR reason = CAST(:reason AS varchar)
				 ORDER BY at DESC, entry_id COLLATE "C" DESC
				 LIMIT :limit
				""").param("userId", userId).param("reason", reason).param("limit", limit)
				.query((rs, row) -> new Entry(rs.getString("entry_id"), rs.getString("reason"), rs.getLong("amount"),
						rs.getObject("at", OffsetDateTime.class).toInstant(), rs.getString("tx_hash"), null))
				.list();
		return new WalletEntrySlice(entries, totals[0], totals[1], totals[2], limit);
	}
}
