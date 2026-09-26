package com.ssafy.aicc.artwork.outbox;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * {@code artwork_outbox} 전달 상태(V37). 이벤트를 쓰는 쪽은 DB 트리거다 — 여기는 읽고 닫기만 한다.
 *
 * <p>HTTP 전달은 Identity outbox 와 같은 방식이다 — 시도 횟수를 조건으로 거는 CAS 로 한 항목을 한 worker 만 보낸다.
 * 같은 프로세스 전달은 {@code FOR UPDATE SKIP LOCKED} 로 집어 반영과 닫기를 한 트랜잭션에 한다.
 */
@Repository
class ArtworkOutbox {

	private final JdbcClient jdbc;

	ArtworkOutbox(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 같은 프로세스 전달용. 부른 쪽 트랜잭션 안에서 잠근다 — 다른 worker 는 건너뛴다 */
	List<Envelope> lockPending(int batchSize) {
		return jdbc.sql("""
				SELECT id, event_id, event_type, schema_version, aggregate_id, trace_id, payload, occurred_at,
				       delivery_attempts
				FROM artwork_outbox
				WHERE status = 'PENDING'
				ORDER BY id
				LIMIT :batchSize
				FOR UPDATE SKIP LOCKED
				""")
				.param("batchSize", batchSize)
				.query((row, index) -> envelope(row))
				.list();
	}

	List<Envelope> due(OffsetDateTime now, int batchSize) {
		return jdbc.sql("""
				SELECT id, event_id, event_type, schema_version, aggregate_id, trace_id, payload, occurred_at,
				       delivery_attempts
				FROM artwork_outbox
				WHERE status = 'PENDING'
				  AND (next_attempt_at IS NULL OR next_attempt_at <= :now)
				ORDER BY id
				LIMIT :batchSize
				""")
				.param("now", now)
				.param("batchSize", batchSize)
				.query((row, index) -> envelope(row))
				.list();
	}

	boolean reserve(Envelope event, OffsetDateTime now, OffsetDateTime leaseUntil) {
		return jdbc.sql("""
				UPDATE artwork_outbox
				SET delivery_attempts = delivery_attempts + 1,
				    next_attempt_at = :leaseUntil
				WHERE id = :id
				  AND status = 'PENDING'
				  AND delivery_attempts = :oldAttempts
				  AND (next_attempt_at IS NULL OR next_attempt_at <= :now)
				""")
				.param("id", event.id())
				.param("oldAttempts", event.deliveryAttempts())
				.param("now", now)
				.param("leaseUntil", leaseUntil)
				.update() == 1;
	}

	/** @param attempts 예약한 뒤의 시도 횟수. 같은 프로세스 전달은 예약하지 않으므로 행의 값 그대로다 */
	void markDelivered(long id, int attempts) {
		jdbc.sql("""
				UPDATE artwork_outbox
				SET status = 'DELIVERED', delivered_at = CURRENT_TIMESTAMP, next_attempt_at = NULL, last_error = NULL
				WHERE id = :id AND status = 'PENDING' AND delivery_attempts = :attempts
				""")
				.param("id", id)
				.param("attempts", attempts)
				.update();
	}

	void retryAfter(long id, int attempts, OffsetDateTime nextAttemptAt, String error) {
		jdbc.sql("""
				UPDATE artwork_outbox
				SET next_attempt_at = :nextAttemptAt, last_error = :error
				WHERE id = :id AND status = 'PENDING' AND delivery_attempts = :attempts
				""")
				.param("id", id)
				.param("attempts", attempts)
				.param("nextAttemptAt", nextAttemptAt)
				.param("error", truncate(error))
				.update();
	}

	/** 재시도해도 소용없는 거절. 사람이 원인을 고친 뒤 status 를 PENDING 으로 돌리면 다시 나간다 */
	void markFailed(long id, int attempts, String error) {
		jdbc.sql("""
				UPDATE artwork_outbox
				SET status = 'FAILED', next_attempt_at = NULL, last_error = :error
				WHERE id = :id AND status = 'PENDING' AND delivery_attempts = :attempts
				""")
				.param("id", id)
				.param("attempts", attempts)
				.param("error", truncate(error))
				.update();
	}

	private static Envelope envelope(java.sql.ResultSet row) throws java.sql.SQLException {
		return new Envelope(row.getLong("id"), row.getString("event_id"), row.getString("event_type"),
				row.getInt("schema_version"), row.getString("aggregate_id"), row.getString("trace_id"),
				row.getString("payload"), row.getObject("occurred_at", OffsetDateTime.class),
				row.getInt("delivery_attempts"));
	}

	private static String truncate(String value) {
		if (value == null) {
			return null;
		}
		return value.length() <= 500 ? value : value.substring(0, 500);
	}

	/** 상위 설계 §6 envelope 의 필드를 모두 담는다 */
	record Envelope(long id, String eventId, String eventType, int schemaVersion, String aggregateId, String traceId,
			String payload, OffsetDateTime occurredAt, int deliveryAttempts) {
	}
}
