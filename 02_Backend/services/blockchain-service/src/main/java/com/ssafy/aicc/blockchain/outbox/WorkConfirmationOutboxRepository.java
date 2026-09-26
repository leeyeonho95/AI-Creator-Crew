package com.ssafy.aicc.blockchain.outbox;

import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class WorkConfirmationOutboxRepository {
	private final JdbcClient jdbc;

	WorkConfirmationOutboxRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	List<PendingConfirmation> due(OffsetDateTime now, int batchSize) {
		return jdbc.sql("""
				SELECT id, event_id, request_id, artwork_id, work_id, confirmed_at, delivery_attempts
				FROM work_registration_confirmation_outbox
				WHERE delivered_at IS NULL
				  AND failed_at IS NULL
				  AND (next_attempt_at IS NULL OR next_attempt_at <= :now)
				ORDER BY id
				LIMIT :batchSize
				""")
				.param("now", now)
				.param("batchSize", batchSize)
				.query((row, index) -> new PendingConfirmation(
						row.getLong("id"), row.getString("event_id"), row.getString("request_id"),
						row.getLong("artwork_id"), row.getBigDecimal("work_id").toBigIntegerExact(),
						row.getObject("confirmed_at", OffsetDateTime.class),
						row.getInt("delivery_attempts")))
				.list();
	}

	boolean reserve(PendingConfirmation event, OffsetDateTime now, OffsetDateTime leaseUntil) {
		return jdbc.sql("""
				UPDATE work_registration_confirmation_outbox
				SET delivery_attempts = delivery_attempts + 1,
				    next_attempt_at = :leaseUntil
				WHERE id = :id
				  AND delivered_at IS NULL
				  AND failed_at IS NULL
				  AND delivery_attempts = :oldAttempts
				  AND (next_attempt_at IS NULL OR next_attempt_at <= :now)
				""")
				.param("id", event.id())
				.param("oldAttempts", event.deliveryAttempts())
				.param("now", now)
				.param("leaseUntil", leaseUntil)
				.update() == 1;
	}

	void markDelivered(PendingConfirmation event, OffsetDateTime deliveredAt) {
		jdbc.sql("""
				UPDATE work_registration_confirmation_outbox
				SET delivered_at = :deliveredAt, next_attempt_at = NULL
				WHERE id = :id AND delivered_at IS NULL AND failed_at IS NULL
				  AND delivery_attempts = :attempts
				""")
				.param("id", event.id())
				.param("attempts", event.deliveryAttempts() + 1)
				.param("deliveredAt", deliveredAt)
				.update();
	}

	void retryAfter(PendingConfirmation event, OffsetDateTime nextAttemptAt) {
		jdbc.sql("""
				UPDATE work_registration_confirmation_outbox
				SET next_attempt_at = :nextAttemptAt
				WHERE id = :id AND delivered_at IS NULL AND failed_at IS NULL
				  AND delivery_attempts = :attempts
				""")
				.param("id", event.id())
				.param("attempts", event.deliveryAttempts() + 1)
				.param("nextAttemptAt", nextAttemptAt)
				.update();
	}

	void markRejected(PendingConfirmation event, OffsetDateTime failedAt, int status) {
		jdbc.sql("""
				UPDATE work_registration_confirmation_outbox
				SET failed_at = :failedAt, failure_status = :status, next_attempt_at = NULL
				WHERE id = :id AND delivered_at IS NULL AND failed_at IS NULL
				  AND delivery_attempts = :attempts
				""")
				.param("id", event.id())
				.param("attempts", event.deliveryAttempts() + 1)
				.param("failedAt", failedAt)
				.param("status", status)
				.update();
	}

	record PendingConfirmation(
			long id,
			String eventId,
			String requestId,
			long artworkId,
			BigInteger workId,
			OffsetDateTime confirmedAt,
			int deliveryAttempts
	) {
	}
}
