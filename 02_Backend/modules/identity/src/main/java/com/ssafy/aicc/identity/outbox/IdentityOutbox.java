package com.ssafy.aicc.identity.outbox;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.identity.LocalIdentityEventSink;
import com.ssafy.aicc.common.trace.TraceIdContext;

/**
 * {@code identity_outbox} 읽기·쓰기. 기록은 업무 변경과 같은 트랜잭션에서 부른다.
 *
 * <p>전달 상태 갱신은 Blockchain 전환 흐름의 작품 등록 확정 outbox 와 같은 방식이다 — 시도 횟수를
 * 조건으로 거는 CAS 로 한 항목을 한 worker 만 전달하게 한다.
 */
@Repository
public class IdentityOutbox {

	private static final Logger log = LoggerFactory.getLogger(IdentityOutbox.class);

	public static final String WALLET_LINKED = "identity.wallet-linked.v1";
	public static final String USER_CREATED = "identity.user-created.v1";
	public static final String PROFILE_CHANGED = "identity.profile-changed.v1";

	private final JdbcClient jdbc;
	private final ObjectMapper objectMapper;
	private final ObjectProvider<LocalIdentityEventSink> localSinks;
	private final IdentityOutboxProperties properties;

	IdentityOutbox(
			JdbcClient jdbc,
			ObjectMapper objectMapper,
			ObjectProvider<LocalIdentityEventSink> localSinks,
			IdentityOutboxProperties properties
	) {
		this.jdbc = jdbc;
		this.objectMapper = objectMapper;
		this.localSinks = localSinks;
		this.properties = properties;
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

	/**
	 * 새 사용자. 최초 로그인·가입과 같은 트랜잭션에서, 사용자 행을 flush 한 뒤 부른다.
	 * 한 사용자에 한 번이다({@code identity:user-created:<id>}).
	 */
	public void appendUserCreated(long userId) {
		appendProfileSnapshot(USER_CREATED, "identity:user-created:" + userId, userId);
	}

	/**
	 * 공개 프로필(닉네임·handle·사진·상태·멘토 표시)이 바뀌었다. 변경을 flush 한 뒤 같은 트랜잭션에서 부른다.
	 *
	 * <p>부를 때마다 {@code users.profile_version} 을 1 올리고(V34) 그 값을 {@code eventId} 와 payload 버전으로
	 * 쓴다 — 소비자는 더 낮은 버전을 버린다({@code features/identity/msa-identity-service.md} §6.2). JPA 의
	 * {@code users.version} 은 쓰지 않는다: raw SQL 로 바꾸는 사진까지 그 값을 올리면 같은 사용자의 JPA 변경과
	 * 낙관적 잠금이 부딪힌다. UPDATE 가 행을 잠그므로 같은 사용자의 동시 변경도 번호가 겹치지 않는다.
	 */
	public void appendProfileChanged(long userId) {
		long version = jdbc.sql("UPDATE users SET profile_version = profile_version + 1 WHERE id = :id"
						+ " RETURNING profile_version")
				.param("id", userId).query(Long.class).single();
		appendProfileSnapshot(PROFILE_CHANGED, "identity:profile-changed:" + userId + ":" + version, userId);
	}

	/**
	 * 같은 프로세스에 읽기 모델이 있으면({@link LocalIdentityEventSink}, 여럿이면 모두) 같은 트랜잭션에서 바로
	 * 반영한다. 이때 프로필 relay 가 꺼져 있으면 받을 곳이 그 읽기 모델들뿐이므로 outbox 행을 DELIVERED 로 닫는다 — 안 그러면
	 * app 단독 배포에서 PENDING 이 끝없이 쌓인다. relay 가 켜져 있으면 행을 그대로 두고 relay 도 보낸다(받는
	 * 쪽이 eventId 로 거른다).
	 */
	private void appendProfileSnapshot(String eventType, String eventId, long userId) {
		ProfileSnapshot snapshot = jdbc.sql("""
				SELECT id, nickname, handle, profile_image, status, is_mentor, wallet_address, profile_version, created_at
				FROM users WHERE id = :id
				""")
				.param("id", userId)
				.query((row, index) -> new ProfileSnapshot(
						Long.toString(row.getLong("id")), row.getString("nickname"), row.getString("handle"),
						row.getString("profile_image"), row.getString("status"), row.getBoolean("is_mentor"),
						row.getString("wallet_address"), row.getLong("profile_version"), row.getObject("created_at", OffsetDateTime.class).toInstant()))
				.single();
		String payload = objectMapper.writeValueAsString(snapshot);
		jdbc.sql("""
				INSERT INTO identity_outbox
				    (event_id, event_type, schema_version, aggregate_id, trace_id, payload, occurred_at, next_attempt_at)
				VALUES (:eventId, :eventType, 1, :aggregateId, :traceId, :payload, :occurredAt, :occurredAt)
				ON CONFLICT (event_id) DO NOTHING
				""")
				.param("eventId", eventId)
				.param("eventType", eventType)
				.param("aggregateId", Long.toString(userId))
				.param("traceId", TraceIdContext.currentOrCreate())
				.param("payload", payload)
				.param("occurredAt", OffsetDateTime.now(ZoneOffset.UTC))
				.update();
		List<LocalIdentityEventSink> sinks = localSinks.orderedStream().toList();
		if (sinks.isEmpty()) {
			return;
		}
		boolean allAccepted = true;
		for (LocalIdentityEventSink sink : sinks) {
			if (!sink.accept(eventId, eventType, payload)) {
				// Identity 가 만든 스냅샷을 읽기 모델이 거절했다 — 열 크기·상태 값이 두 쪽에서 어긋났다는 뜻이다.
				// 행은 PENDING 으로 남긴다. 원인을 고친 뒤 relay 를 켜면 다시 나간다
				log.warn("사용자 읽기 모델이 프로필 스냅샷을 거절했다 eventId={}, sink={}", eventId,
						sink.getClass().getSimpleName());
				allAccepted = false;
			}
		}
		if (!allAccepted) {
			return;
		}
		if (!properties.profileRelayEnabled()) {
			jdbc.sql("""
					UPDATE identity_outbox
					SET status = 'DELIVERED', delivered_at = CURRENT_TIMESTAMP, next_attempt_at = NULL
					WHERE event_id = :eventId AND status = 'PENDING'
					""")
					.param("eventId", eventId)
					.update();
		}
	}

	/**
	 * 이 수신처에 아직 안 간 프로필 이벤트. 일은 outbox 행이 PENDING 인 동안에만 있다 — 모든 수신처가 끝나면
	 * {@link #closeProfileEvents} 가 행을 닫는다. {@code deliveryAttempts} 는 이 수신처에 보낸 횟수다.
	 */
	List<PendingEnvelope> dueProfileDeliveries(String consumer, OffsetDateTime now, List<String> eventTypes,
			int batchSize) {
		return jdbc.sql("""
				SELECT o.id, o.event_id, o.event_type, o.schema_version, o.aggregate_id, o.trace_id, o.payload,
				       o.occurred_at, COALESCE(d.delivery_attempts, 0) AS delivery_attempts
				FROM identity_outbox o
				LEFT JOIN identity_profile_deliveries d ON d.outbox_id = o.id AND d.consumer = :consumer
				WHERE o.status = 'PENDING'
				  AND o.event_type IN (:eventTypes)
				  AND (d.outbox_id IS NULL
				       OR (d.status = 'PENDING' AND (d.next_attempt_at IS NULL OR d.next_attempt_at <= :now)))
				ORDER BY o.id
				LIMIT :batchSize
				""")
				.param("consumer", consumer)
				.param("eventTypes", eventTypes)
				.param("now", now)
				.param("batchSize", batchSize)
				.query((row, index) -> new PendingEnvelope(
						row.getLong("id"), row.getString("event_id"), row.getString("event_type"),
						row.getInt("schema_version"), row.getString("aggregate_id"), row.getString("trace_id"),
						row.getString("payload"), row.getObject("occurred_at", OffsetDateTime.class),
						row.getInt("delivery_attempts")))
				.list();
	}

	/** 한 수신처에 한 worker 만 보내게 시도 횟수로 CAS 한다. 처음이면 줄을 만든다 */
	boolean reserveDelivery(PendingEnvelope event, String consumer, OffsetDateTime now, OffsetDateTime leaseUntil) {
		return jdbc.sql("""
				INSERT INTO identity_profile_deliveries AS d (outbox_id, consumer, delivery_attempts, next_attempt_at)
				VALUES (:id, :consumer, 1, :leaseUntil)
				ON CONFLICT (outbox_id, consumer) DO UPDATE
				SET delivery_attempts = d.delivery_attempts + 1,
				    next_attempt_at = :leaseUntil
				WHERE d.status = 'PENDING'
				  AND d.delivery_attempts = :oldAttempts
				  AND (d.next_attempt_at IS NULL OR d.next_attempt_at <= :now)
				""")
				.param("id", event.id())
				.param("consumer", consumer)
				.param("oldAttempts", event.deliveryAttempts())
				.param("now", now)
				.param("leaseUntil", leaseUntil)
				.update() == 1;
	}

	void markDeliveryDelivered(PendingEnvelope event, String consumer, OffsetDateTime deliveredAt) {
		finishDelivery(event, consumer, "DELIVERED", deliveredAt, null, null);
	}

	void retryDeliveryAfter(PendingEnvelope event, String consumer, OffsetDateTime nextAttemptAt, String error) {
		finishDelivery(event, consumer, "PENDING", null, nextAttemptAt, error);
	}

	/** 재시도해도 소용없는 거절. 원인을 고친 뒤 이 줄을 PENDING 으로 돌리고 outbox 행도 PENDING 이면 다시 나간다 */
	void markDeliveryFailed(PendingEnvelope event, String consumer, String error) {
		finishDelivery(event, consumer, "FAILED", null, null, error);
	}

	private void finishDelivery(PendingEnvelope event, String consumer, String status, OffsetDateTime deliveredAt,
			OffsetDateTime nextAttemptAt, String error) {
		jdbc.sql("""
				UPDATE identity_profile_deliveries
				SET status = :status, delivered_at = :deliveredAt, next_attempt_at = :nextAttemptAt, last_error = :error
				WHERE outbox_id = :id AND consumer = :consumer AND status = 'PENDING' AND delivery_attempts = :attempts
				""")
				.param("status", status)
				.param("deliveredAt", deliveredAt)
				.param("nextAttemptAt", nextAttemptAt)
				.param("error", truncate(error))
				.param("id", event.id())
				.param("consumer", consumer)
				.param("attempts", event.deliveryAttempts() + 1)
				.update();
	}

	/**
	 * 설정된 모든 수신처가 끝난 프로필 이벤트의 outbox 행을 닫는다 — 모두 DELIVERED 면 DELIVERED, 하나라도
	 * FAILED 면 FAILED. 운영자는 outbox 행만 보고 "끝나지 않은 이벤트"를 알 수 있다.
	 */
	void closeProfileEvents(List<String> consumers, List<String> eventTypes) {
		jdbc.sql("""
				UPDATE identity_outbox o
				SET status = CASE WHEN done.failed > 0 THEN 'FAILED' ELSE 'DELIVERED' END,
				    delivered_at = CASE WHEN done.failed > 0 THEN NULL ELSE CURRENT_TIMESTAMP END,
				    next_attempt_at = NULL,
				    last_error = CASE WHEN done.failed > 0 THEN done.errors ELSE NULL END
				FROM (
				    -- 아직 열린(PENDING) 프로필 이벤트에서 출발한다. 끝난 전달 이력 전체를 매 주기 훑지 않는다(3b 검증)
				    SELECT d.outbox_id,
				           count(*) FILTER (WHERE d.status = 'FAILED') AS failed,
				           left(string_agg(d.consumer || ': ' || d.last_error, '; ') FILTER (WHERE d.status = 'FAILED'),
				                500) AS errors
				    FROM identity_outbox pending
				    JOIN identity_profile_deliveries d ON d.outbox_id = pending.id
				    WHERE pending.status = 'PENDING' AND pending.event_type IN (:eventTypes)
				      AND d.consumer IN (:consumers) AND d.status IN ('DELIVERED', 'FAILED')
				    GROUP BY d.outbox_id
				    HAVING count(*) = :consumerCount
				) done
				WHERE o.id = done.outbox_id AND o.status = 'PENDING' AND o.event_type IN (:eventTypes)
				""")
				.param("consumers", consumers)
				.param("consumerCount", consumers.size())
				.param("eventTypes", eventTypes)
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

	/**
	 * {@code user-created}·{@code profile-changed} 의 payload. §2.1 공개 필드 여섯 개와 지갑, 버전이다.
	 * 멘토 설정(가격 등)은 Mentoring 소유라 넣지 않는다. {@code isMentor} 는 {@code users.is_mentor} 원값이다.
	 * 지갑은 온체인에 공개된 값이고, 멘토링처럼 받는 쪽이 지갑을 보여야 하는 읽기 모델이 쓴다.
	 */
	record ProfileSnapshot(
			String userId, String nickname, String handle, String profileImageKey, String status,
			boolean isMentor, String walletAddress, long version, Instant createdAt) {
	}

	/**
	 * 전달용 한 줄. {@code features/msa-migration-design.md} §6 envelope 의 필드를 모두 담는다.
	 * {@code deliveryAttempts} 는 한 수신처에 보낸 횟수다.
	 */
	record PendingEnvelope(
			long id, String eventId, String eventType, int schemaVersion, String aggregateId, String traceId,
			String payload, OffsetDateTime occurredAt, int deliveryAttempts) {
	}
}
