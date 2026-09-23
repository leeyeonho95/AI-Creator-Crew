package com.ssafy.aicc.evaluation.adapter;

import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 투표·게임 보상 청구를 Blockchain Service 에 넘겼는지 적는 장부(V31 {@code reward_dispatched_at}).
 *
 * <p>원격 호출이 끝난 <b>뒤</b> 짧은 UPDATE 하나로 적는다. HTTP 를 기다리는 동안 트랜잭션을 열지 않는다.
 * 적기 전에 프로세스가 죽으면 reconciler 가 같은 claimId 로 다시 보낸다 — 멱등이라 안전하다.
 */
@Component
class RewardDispatchLedger {

	private final JdbcClient jdbc;

	RewardDispatchLedger(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	void sessionDispatched(long claimId) {
		jdbc.sql("UPDATE play_sessions SET reward_dispatched_at = CURRENT_TIMESTAMP"
						+ " WHERE reward_claim_id = :claimId AND reward_dispatched_at IS NULL")
				.param("claimId", claimId).update();
	}

	void gameDispatched(long claimId) {
		jdbc.sql("UPDATE game_sessions SET reward_dispatched_at = CURRENT_TIMESTAMP"
						+ " WHERE reward_claim_id = :claimId AND reward_dispatched_at IS NULL")
				.param("claimId", claimId).update();
	}

	/** 끝난 지 {@code finishedBefore} 가 지났는데 아직 안 넘긴 투표 보상. claimId 순 */
	List<PendingClaim> pendingSessions(long afterClaimId, Instant finishedBefore, int limit) {
		return jdbc.sql("""
						SELECT reward_claim_id, user_id, completed_pairs
						  FROM play_sessions
						 WHERE reward_claim_id IS NOT NULL AND reward_dispatched_at IS NULL
						   AND reward_claim_id > :after AND finished_at < :before
						 ORDER BY reward_claim_id
						 LIMIT :limit
						""")
				.param("after", afterClaimId)
				.param("before", java.sql.Timestamp.from(finishedBefore))
				.param("limit", limit)
				.query((rs, n) -> new PendingClaim(rs.getLong(1), rs.getLong(2), rs.getInt(3)))
				.list();
	}

	/** 끝난 지 {@code finishedBefore} 가 지났는데 아직 안 넘긴 게임 보상. claimId 순 */
	List<PendingClaim> pendingGames(long afterClaimId, Instant finishedBefore, int limit) {
		return jdbc.sql("""
						SELECT reward_claim_id, user_id, earned_tokens
						  FROM game_sessions
						 WHERE reward_claim_id IS NOT NULL AND reward_dispatched_at IS NULL
						   AND reward_claim_id > :after AND finished_at < :before
						 ORDER BY reward_claim_id
						 LIMIT :limit
						""")
				.param("after", afterClaimId)
				.param("before", java.sql.Timestamp.from(finishedBefore))
				.param("limit", limit)
				.query((rs, n) -> new PendingClaim(rs.getLong(1), rs.getLong(2), rs.getInt(3)))
				.list();
	}

	/** @param amount 투표는 완료 쌍 수, 게임은 지급 예정 토큰 */
	record PendingClaim(long claimId, long userId, int amount) {
	}
}
