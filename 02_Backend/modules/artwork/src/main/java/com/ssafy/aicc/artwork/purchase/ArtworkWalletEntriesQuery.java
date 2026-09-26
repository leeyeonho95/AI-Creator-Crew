package com.ssafy.aicc.artwork.purchase;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.WalletEntrySlice;
import com.ssafy.aicc.common.composition.WalletEntrySlice.Entry;

/**
 * 토큰 내역의 Artwork 몫 — 프롬프트 열람권(결정 #36·#37). 산 사람은 가격만큼 음수, 판 사람은 양수다(수수료 없음).
 *
 * <p>구매는 체인으로 직행하므로 {@code prompt_unlocks}(V27, V50 부터 artwork schema)가 우리 쪽 유일한 기록이다. 내부 API 와
 * 같은 프로세스 조립(app 단독)이 같이 쓴다.
 */
@Component
public class ArtworkWalletEntriesQuery {

	public static final Set<String> REASONS = Set.of("PROMPT_BUY", "PROMPT_SELL");

	private static final String ENTRIES = """
			WITH entries AS (
			    SELECT 'prompt-buy-' || u.id AS entry_id, 'PROMPT_BUY' AS reason,
			           -CAST(u.price AS bigint) AS amount, u.created_at AS at, u.tx_hash
			      FROM prompt_unlocks u
			     WHERE u.buyer_id = :userId
			    UNION ALL
			    SELECT 'prompt-sell-' || u.id, 'PROMPT_SELL', CAST(u.price AS bigint), u.created_at, u.tx_hash
			      FROM prompt_unlocks u
			     WHERE u.seller_id = :userId
			)
			""";

	private final JdbcClient jdbc;

	ArtworkWalletEntriesQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** @param reason null 이거나 {@link #REASONS} 중 하나 */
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
