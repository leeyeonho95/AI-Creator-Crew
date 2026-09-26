package com.ssafy.aicc.evaluation.adapter;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 투표·게임 보상 청구의 결과 장부(V31 {@code reward_dispatched_at}, V47 {@code reward_status}).
 *
 * <p>원격 호출이 끝난 <b>뒤</b> 짧은 UPDATE 하나로 적는다. HTTP 를 기다리는 동안 트랜잭션을 열지 않는다.
 * 적기 전에 프로세스가 죽으면 reconciler 가 같은 claimId 로 다시 보낸다 — 멱등이라 안전하다.
 *
 * <p>{@code PENDING} 에서만 다른 상태로 옮긴다. 한 번 끝난 청구(전달·제재 보류·지갑 없음·비활성·실패)는 자동으로 다시
 * 열리지 않는다 — 제재가 풀려도 보류된 청구는 나가지 않는다(결정 #33). 실패만 관리자가 {@link #reopen} 으로 다시 연다.
 */
@Component
public class RewardDispatchLedger {

	/** 일시 장애 재시도 한도. 1분부터 두 배씩 1시간까지 늘려 약 24시간이다 */
	static final int MAX_ATTEMPTS = 30;
	private static final Duration FIRST_RETRY = Duration.ofMinutes(1);
	private static final Duration MAX_RETRY = Duration.ofHours(1);

	private final JdbcClient jdbc;

	RewardDispatchLedger(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 청구의 끝난 상태 */
	public enum Outcome {
		DELIVERED, WITHHELD_SANCTION, WALLET_NOT_LINKED, INACTIVE_MEMBER, FAILED
	}

	/** 청구 종류. 표가 다르다 */
	public enum Kind {
		SESSION("play_sessions"), GAME("game_sessions");

		private final String table;

		Kind(String table) {
			this.table = table;
		}
	}

	void close(Kind kind, long claimId, Outcome outcome, String error) {
		jdbc.sql("UPDATE " + kind.table + " SET reward_status = :status, reward_dispatched_at = CURRENT_TIMESTAMP,"
						+ " reward_next_attempt_at = NULL, reward_last_error = :error"
						+ " WHERE reward_claim_id = :claimId AND reward_status = 'PENDING'")
				.param("status", outcome.name())
				.param("error", truncate(error))
				.param("claimId", claimId)
				.update();
	}

	void sessionDispatched(long claimId) {
		close(Kind.SESSION, claimId, Outcome.DELIVERED, null);
	}

	void gameDispatched(long claimId) {
		close(Kind.GAME, claimId, Outcome.DELIVERED, null);
	}

	/**
	 * 일시 장애로 넘기지 못했다. 시도 횟수를 올리고 다음 시각을 미룬다. 한도를 넘으면 FAILED 로 닫는다.
	 *
	 * @return 이번 호출로 FAILED 가 됐으면 true
	 */
	boolean retryLater(Kind kind, long claimId, String error, Instant now) {
		Optional<Integer> attempts = jdbc.sql("UPDATE " + kind.table + " SET reward_attempts = reward_attempts + 1,"
						+ " reward_last_error = :error,"
						+ " reward_next_attempt_at = :now + (LEAST(:first * power(2, reward_attempts), :max) * interval '1 second')"
						+ " WHERE reward_claim_id = :claimId AND reward_status = 'PENDING'"
						+ " RETURNING reward_attempts")
				.param("error", truncate(error))
				.param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
				.param("first", FIRST_RETRY.toSeconds())
				.param("max", MAX_RETRY.toSeconds())
				.param("claimId", claimId)
				.query(Integer.class)
				.optional();
		if (attempts.isPresent() && attempts.get() >= MAX_ATTEMPTS) {
			close(kind, claimId, Outcome.FAILED, "RETRY_EXHAUSTED: " + error);
			return true;
		}
		return false;
	}

	/** 끝난 지 {@code finishedBefore} 가 지났고 다음 시도 시각이 된 PENDING 청구. claimId 순 */
	List<PendingClaim> pending(Kind kind, long afterClaimId, Instant finishedBefore, Instant now, int limit) {
		String amount = kind == Kind.SESSION ? "completed_pairs" : "earned_tokens";
		return jdbc.sql("SELECT reward_claim_id, user_id, " + amount + " FROM " + kind.table + """
						 WHERE reward_claim_id IS NOT NULL AND reward_status = 'PENDING'
						   AND reward_claim_id > :after AND finished_at < :before
						   AND (reward_next_attempt_at IS NULL OR reward_next_attempt_at <= :now)
						 ORDER BY reward_claim_id
						 LIMIT :limit
						""")
				.param("after", afterClaimId)
				.param("before", OffsetDateTime.ofInstant(finishedBefore, ZoneOffset.UTC))
				.param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
				.param("limit", limit)
				.query((rs, n) -> new PendingClaim(rs.getLong(1), rs.getLong(2), rs.getInt(3)))
				.list();
	}

	List<PendingClaim> pendingSessions(long afterClaimId, Instant finishedBefore, Instant now, int limit) {
		return pending(Kind.SESSION, afterClaimId, finishedBefore, now, limit);
	}

	List<PendingClaim> pendingGames(long afterClaimId, Instant finishedBefore, Instant now, int limit) {
		return pending(Kind.GAME, afterClaimId, finishedBefore, now, limit);
	}

	/**
	 * 운영 목록. 상태별로 본다 — FAILED 는 재처리 대상, WITHHELD_SANCTION·WALLET_NOT_LINKED·INACTIVE_MEMBER 는 보내지 않은
	 * 이유, DELIVERED 는 전송 성공이다. 최근 것부터
	 */
	public List<FailedClaim> byStatus(Kind kind, String status, int offset, int limit) {
		String amount = kind == Kind.SESSION ? "completed_pairs" : "earned_tokens";
		return jdbc.sql("SELECT reward_claim_id, user_id, " + amount + ", reward_attempts, reward_last_error,"
						+ " reward_dispatched_at, reward_status FROM " + kind.table
						+ " WHERE reward_claim_id IS NOT NULL AND reward_status = :status"
						+ " ORDER BY reward_claim_id DESC LIMIT :limit OFFSET :offset")
				.param("status", status)
				.param("limit", limit)
				.param("offset", offset)
				.query((rs, n) -> new FailedClaim(kind, rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getInt(4),
						rs.getString(5), rs.getObject(6, OffsetDateTime.class), rs.getString(7)))
				.list();
	}

	public long countByStatus(Kind kind, String status) {
		return jdbc.sql("SELECT count(*) FROM " + kind.table
						+ " WHERE reward_claim_id IS NOT NULL AND reward_status = :status")
				.param("status", status)
				.query(Long.class).single();
	}

	public Optional<String> status(Kind kind, long claimId) {
		return jdbc.sql("SELECT reward_status FROM " + kind.table + " WHERE reward_claim_id = :claimId")
				.param("claimId", claimId).query(String.class).optional();
	}

	/**
	 * FAILED 청구를 같은 claimId 로 다시 보낼 대상으로 돌린다. 다른 상태는 건드리지 않는다.
	 *
	 * @return 다시 열었으면 true
	 */
	public boolean reopen(Kind kind, long claimId, String note) {
		return jdbc.sql("UPDATE " + kind.table + " SET reward_status = 'PENDING', reward_attempts = 0,"
						+ " reward_next_attempt_at = NULL, reward_dispatched_at = NULL, reward_last_error = :note"
						+ " WHERE reward_claim_id = :claimId AND reward_status = 'FAILED'")
				.param("note", truncate(note))
				.param("claimId", claimId)
				.update() == 1;
	}

	/** FAILED 청구가 이미 Blockchain Service 에 있으면 전달된 것으로 닫는다 */
	public boolean markFailedDelivered(Kind kind, long claimId, String note) {
		return jdbc.sql("UPDATE " + kind.table + " SET reward_status = 'DELIVERED', reward_last_error = :note"
						+ " WHERE reward_claim_id = :claimId AND reward_status = 'FAILED'")
				.param("note", truncate(note))
				.param("claimId", claimId)
				.update() == 1;
	}

	private static String truncate(String value) {
		return value == null || value.length() <= 500 ? value : value.substring(0, 500);
	}

	/** @param amount 투표는 완료 쌍 수, 게임은 지급 예정 토큰 */
	record PendingClaim(long claimId, long userId, int amount) {
	}

	/** @param status 청구 결과 상태(V47) */
	public record FailedClaim(Kind kind, long claimId, long userId, int amount, int attempts, String lastError,
			OffsetDateTime closedAt, String status) {
	}
}
