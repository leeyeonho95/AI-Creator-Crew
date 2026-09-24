package com.ssafy.aicc.studio.internal;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.WalletEntrySlice;
import com.ssafy.aicc.common.composition.WalletEntrySlice.Entry;

/**
 * 토큰 내역의 Studio 몫 — 이미지 생성 차감(결정 #37). 내부 API 와 같은 프로세스 조립(app 단독)이 같이 쓴다.
 *
 * <p>성공한 생성만 담고 금액은 {@code hold_amount} 만큼 음수다. 소각은 사용자가 직접 부르고 해시를 정산으로 보고하므로(V21)
 * 정산이 끝난 것만 해시가 있다.
 */
@Component
public class StudioWalletEntriesQuery {

	public static final String REASON = "STUDIO_GENERATE";

	private static final String FROM = """
			  FROM studio_generate_jobs job
			 WHERE job.user_id = :userId
			   AND job.status = 'SUCCEEDED'
			""";

	private final JdbcClient jdbc;

	StudioWalletEntriesQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public WalletEntrySlice find(long userId, int limit) {
		long[] totals = jdbc.sql("SELECT COALESCE(SUM(job.hold_amount), 0) AS spent, COUNT(*) AS total " + FROM)
				.param("userId", userId)
				.query((rs, row) -> new long[] {rs.getLong("spent"), rs.getLong("total")})
				.single();
		List<Entry> entries = jdbc.sql("""
				SELECT 'studio-' || job.id AS entry_id,
				       -CAST(job.hold_amount AS bigint) AS amount,
				       COALESCE(job.completed_at, job.created_at) AS at,
				       job.settle_tx_hash
				""" + FROM + """
				 ORDER BY at DESC, ('studio-' || job.id) COLLATE "C" DESC
				 LIMIT :limit
				""")
				.param("userId", userId)
				.param("limit", limit)
				.query((rs, row) -> new Entry(rs.getString("entry_id"), REASON, rs.getLong("amount"),
						rs.getObject("at", OffsetDateTime.class).toInstant(), rs.getString("settle_tx_hash"), null))
				.list();
		return new WalletEntrySlice(entries, 0L, totals[0], totals[1], limit);
	}
}
