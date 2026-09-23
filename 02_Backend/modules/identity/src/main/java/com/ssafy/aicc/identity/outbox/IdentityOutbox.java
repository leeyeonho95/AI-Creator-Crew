package com.ssafy.aicc.identity.outbox;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.trace.TraceIdContext;

/**
 * {@code identity_outbox} 읽기·쓰기. 기록은 업무 변경과 같은 트랜잭션에서 부른다.
 *
 * <p>전달 상태 갱신은 Blockchain 전환 흐름의 작품 등록 확정 outbox 와 같은 방식이다 — 시도 횟수를
 * 조건으로 거는 CAS 로 한 항목을 한 worker 만 전달하게 한다.
 */
@Repository
public class IdentityOutbox {

	public static final String WALLET_LINKED = "identity.wallet-linked.v1";

	private final JdbcClient jdbc;
	private final ObjectMapper objectMapper;

	IdentityOutbox(JdbcClient jdbc, ObjectMapper objectMapper) {
		this.jdbc = jdbc;
		this.objectMapper = objectMapper;
	}

	/**
	 * 지갑 최초 연결. 사용자당 한 번뿐이라 eventId 를 사용자 번호로 정한다. 같은 eventId 가 이미
	 * 있으면 아무것도 하지 않는다.
	 */
	public void appendWalletLinked(long userId, String walletAddress, Instant linkedAt) {
		String payload = objectMapper.writeValueAsString(new WalletLinkedPayload(userId, walletAddress, linkedAt));
		jdbc.sql("""
				INSERT INTO identity_outbox
				    (event_id, event_type, schema_version, aggregate_id, trace_id, payload, occurred_at, next_attempt_at)
				VALUES (:eventId, :eventType, 1, :aggregateId, :traceId, :payload, :occurredAt, :occurredAt)
				ON CONFLICT (event_id) DO NOTHING
				""")
				.param("eventId", "identity:wallet-linked:" + userId)
				.param("eventType", WALLET_LINKED)
				.param("aggregateId", Long.toString(userId))
				.param("traceId", TraceIdContext.currentOrCreate())
				.param("payload", payload)
				.param("occurredAt", OffsetDateTime.ofInstant(linkedAt, ZoneOffset.UTC))
				.update();
	}

	List<PendingEvent> due(OffsetDateTime now, String eventType, int batchSize) {
		return jdbc.sql("""
				SELECT id, event_id, trace_id, payload, delivery_attempts
				FROM identity_outbox
				WHERE status = 'PENDING'
				  AND event_type = :eventType
				  AND (next_attempt_at IS NULL OR next_attempt_at <= :now)
				ORDER BY id
				LIMIT :batchSize
				""")
				.param("eventType", eventType)
				.param("now", now)
				.param("batchSize", batchSize)
				.query((row, index) -> new PendingEvent(
						row.getLong("id"), row.getString("event_id"), row.getString("trace_id"),
						row.getString("payload"), row.getInt("delivery_attempts")))
				.list();
	}

	boolean reserve(PendingEvent event, OffsetDateTime now, OffsetDateTime leaseUntil) {
		return jdbc.sql("""
				UPDATE identity_outbox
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

	void markDelivered(PendingEvent event, OffsetDateTime deliveredAt) {
		jdbc.sql("""
				UPDATE identity_outbox
				SET status = 'DELIVERED', delivered_at = :deliveredAt, next_attempt_at = NULL, last_error = NULL
				WHERE id = :id AND status = 'PENDING' AND delivery_attempts = :attempts
				""")
				.param("id", event.id())
				.param("attempts", event.deliveryAttempts() + 1)
				.param("deliveredAt", deliveredAt)
				.update();
	}

	void retryAfter(PendingEvent event, OffsetDateTime nextAttemptAt, String error) {
		jdbc.sql("""
				UPDATE identity_outbox
				SET next_attempt_at = :nextAttemptAt, last_error = :error
				WHERE id = :id AND status = 'PENDING' AND delivery_attempts = :attempts
				""")
				.param("id", event.id())
				.param("attempts", event.deliveryAttempts() + 1)
				.param("nextAttemptAt", nextAttemptAt)
				.param("error", truncate(error))
				.update();
	}

	/** 재시도해도 소용없는 거절. 사람이 원인을 고친 뒤 status 를 PENDING 으로 돌리면 다시 전달된다 */
	void markFailed(PendingEvent event, String error) {
		jdbc.sql("""
				UPDATE identity_outbox
				SET status = 'FAILED', next_attempt_at = NULL, last_error = :error
				WHERE id = :id AND status = 'PENDING' AND delivery_attempts = :attempts
				""")
				.param("id", event.id())
				.param("attempts", event.deliveryAttempts() + 1)
				.param("error", truncate(error))
				.update();
	}

	private static String truncate(String value) {
		if (value == null) {
			return null;
		}
		return value.length() <= 500 ? value : value.substring(0, 500);
	}

	record PendingEvent(long id, String eventId, String traceId, String payload, int deliveryAttempts) {
	}

	record WalletLinkedPayload(long userId, String walletAddress, Instant linkedAt) {
	}
}
