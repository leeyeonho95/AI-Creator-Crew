package com.ssafy.aicc.evaluation.internal;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.WalletEntrySlice;
import com.ssafy.aicc.common.composition.WalletEntrySlice.Entry;

/**
 * 토큰 내역의 Evaluation 몫 — 투표·게임 보상(결정 #37). 내부 API 와 같은 프로세스 조립(app 단독)이 같이 쓴다.
 *
 * <p>금액은 투표가 완료 쌍 수 × 2({@code RewardOutcome.confirmed}), 게임이 기록된 {@code earned_tokens} 다(난이도별 2·5·9 T 를
 * 이미 합산한 값이라 다시 계산하지 않는다). 보상 청구가 붙은 행만 담고, 제재 보류·지갑 없음·비활성·실패 청구는 받은 토큰이 아니므로
 * 뺀다(결정 #33). 체인 확정 여부와 해시는 Blockchain 소유라 {@code txHash} 는 비우고 {@code requestId} 를 준다.
 */
@Component
public class EvaluationWalletEntriesQuery {

	public static final Set<String> REASONS = Set.of("VOTE_SESSION", "GAME");

	private static final String ENTRIES = """
			WITH entries AS (
			    SELECT 'vote-' || session.id AS entry_id, 'VOTE_SESSION' AS reason,
			           CAST(session.completed_pairs AS bigint) * 2 AS amount,
			           COALESCE(session.finished_at, session.created_at) AS at,
			           'reward:session:' || session.reward_claim_id AS request_id
			      FROM play_sessions session
			     WHERE session.user_id = :userId
			       AND session.reward_claim_id IS NOT NULL
			       AND session.completed_pairs > 0
			       AND session.reward_status IN ('PENDING', 'DELIVERED')
			    UNION ALL
			    SELECT 'game-' || game.id, 'GAME', CAST(game.earned_tokens AS bigint),
			           game.finished_at, 'reward:game:' || game.reward_claim_id
			      FROM game_sessions game
			     WHERE game.user_id = :userId
			       AND game.reward_claim_id IS NOT NULL
			       AND game.earned_tokens > 0
			       AND game.reward_status IN ('PENDING', 'DELIVERED')
			)
			""";

	private final JdbcClient jdbc;

	EvaluationWalletEntriesQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** @param reason null 이거나 {@link #REASONS} 중 하나 */
	public WalletEntrySlice find(long userId, String reason, int limit) {
		long[] totals = jdbc.sql(ENTRIES + """
				SELECT COALESCE(SUM(amount), 0) AS earned,
				       COUNT(*) FILTER (WHERE CAST(:reason AS varchar) IS NULL
				                        OR reason = CAST(:reason AS varchar)) AS total
				  FROM entries
				""").param("userId", userId).param("reason", reason)
				.query((rs, row) -> new long[] {rs.getLong("earned"), rs.getLong("total")}).single();
		List<Entry> entries = jdbc.sql(ENTRIES + """
				SELECT entry_id, reason, amount, at, request_id
				  FROM entries
				 WHERE CAST(:reason AS varchar) IS NULL OR reason = CAST(:reason AS varchar)
				 ORDER BY at DESC, entry_id COLLATE "C" DESC
				 LIMIT :limit
				""").param("userId", userId).param("reason", reason).param("limit", limit)
				.query((rs, row) -> new Entry(rs.getString("entry_id"), rs.getString("reason"), rs.getLong("amount"),
						rs.getObject("at", OffsetDateTime.class).toInstant(), null, rs.getString("request_id")))
				.list();
		return new WalletEntrySlice(entries, totals[0], 0L, totals[1], limit);
	}
}
