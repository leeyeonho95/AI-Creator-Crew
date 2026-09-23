package com.ssafy.aicc.admin.account;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 제재가 정한 계정 상태를 Identity 로 보낼 의도(V46, 결정 #30). 기록은 제재 트랜잭션 안에서, 전달은
 * {@link AccountStatusRelay} 가 커밋 뒤에 한다.
 */
@Component
public class AccountStatusOutbox {

	private final JdbcClient jdbc;

	AccountStatusOutbox(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 부른 쪽 트랜잭션에 함께 들어간다(제재 기록과 같이 커밋되거나 같이 사라진다) */
	public void append(long userId, String targetStatus, String reason, Instant now) {
		jdbc.sql("""
				INSERT INTO account_status_outbox (user_id, target_status, reason, next_attempt_at, created_at)
				VALUES (:userId, :target, :reason, :now, :now)
				""")
				.param("userId", userId)
				.param("target", targetStatus)
				.param("reason", reason == null || reason.length() <= 500 ? reason : reason.substring(0, 500))
				.param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
				.update();
	}

	/**
	 * 보낼 의도를 집는다. 같은 사용자의 더 새 의도가 있으면 옛 것은 SUPERSEDED 로 닫는다(최종 상태만 중요하다). 집은
	 * 행은 {@code lease} 만큼 다음 시도를 미뤄 두므로, 보내는 동안 프로세스가 죽어도 그 뒤에 다시 집힌다.
	 */
	@Transactional
	List<Intent> claimDue(Instant now, int limit, Duration lease) {
		jdbc.sql("""
				UPDATE account_status_outbox older
				   SET status = 'SUPERSEDED', completed_at = :now
				 WHERE older.status = 'PENDING'
				   AND EXISTS (SELECT 1 FROM account_status_outbox newer
				                WHERE newer.user_id = older.user_id AND newer.id > older.id)
				""").param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC)).update();
		List<Intent> due = jdbc.sql("""
				SELECT id, user_id, target_status, reason, attempts FROM account_status_outbox
				 WHERE status = 'PENDING' AND next_attempt_at <= :now
				 ORDER BY id
				 LIMIT :limit
				 FOR UPDATE SKIP LOCKED
				""")
				.param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
				.param("limit", limit)
				.query((rs, row) -> new Intent(rs.getLong("id"), rs.getLong("user_id"), rs.getString("target_status"),
						rs.getString("reason"), rs.getInt("attempts")))
				.list();
		if (!due.isEmpty()) {
			jdbc.sql("UPDATE account_status_outbox SET next_attempt_at = :until WHERE id IN (:ids)")
					.param("until", OffsetDateTime.ofInstant(now.plus(lease), ZoneOffset.UTC))
					.param("ids", due.stream().map(Intent::id).toList())
					.update();
		}
		return due;
	}

	void delivered(long id, Instant now) {
		close(id, "DELIVERED", null, now);
	}

	void failed(long id, String error, Instant now) {
		close(id, "FAILED", error, now);
	}

	void retryLater(long id, String error, Instant nextAttemptAt) {
		jdbc.sql("""
				UPDATE account_status_outbox
				   SET attempts = attempts + 1, last_error = :error, next_attempt_at = :next
				 WHERE id = :id AND status = 'PENDING'
				""")
				.param("id", id)
				.param("error", truncate(error))
				.param("next", OffsetDateTime.ofInstant(nextAttemptAt, ZoneOffset.UTC))
				.update();
	}

	private void close(long id, String status, String error, Instant now) {
		jdbc.sql("""
				UPDATE account_status_outbox
				   SET status = :status, last_error = :error, completed_at = :now
				 WHERE id = :id AND status = 'PENDING'
				""")
				.param("id", id)
				.param("status", status)
				.param("error", truncate(error))
				.param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
				.update();
	}

	private static String truncate(String value) {
		return value == null || value.length() <= 500 ? value : value.substring(0, 500);
	}

	record Intent(long id, long userId, String targetStatus, String reason, int attempts) {
	}
}
