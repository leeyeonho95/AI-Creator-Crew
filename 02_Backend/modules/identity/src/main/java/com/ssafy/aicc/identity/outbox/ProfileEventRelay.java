package com.ssafy.aicc.identity.outbox;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.identity.outbox.IdentityOutbox.PendingEnvelope;

/**
 * {@code identity.user-created.v1}·{@code identity.profile-changed.v1} 을 사용자 읽기 모델로 보낸다
 * ({@code features/identity/msa-identity-service.md} §6.2, §6.3 B2).
 *
 * <p>받는 쪽({@code POST /internal/v1/identity-events})은 {@code eventId} 로 중복을 거르고 버전이 낮은 것을
 * 버린다. 그래서 timeout 뒤 같은 이벤트를 다시 보내도 안전하다. 오류 분류는 {@link WalletLinkedRelay} 와 같다 —
 * 400·404·409·422 는 다시 보내도 같은 답이라 FAILED, 나머지는 두 배씩 늘리는 간격으로 재시도한다.
 *
 * <p>받는 쪽을 기다리는 동안 DB 트랜잭션을 열지 않는다.
 */
class ProfileEventRelay {

	private static final Logger log = LoggerFactory.getLogger(ProfileEventRelay.class);
	private static final Set<Integer> PERMANENT_REJECTIONS = Set.of(400, 404, 409, 422);
	private static final List<String> EVENT_TYPES = List.of(IdentityOutbox.USER_CREATED, IdentityOutbox.PROFILE_CHANGED);

	private final IdentityOutbox outbox;
	private final RestClient client;
	private final ObjectMapper objectMapper;
	private final IdentityOutboxProperties properties;

	ProfileEventRelay(IdentityOutbox outbox, RestClient client, ObjectMapper objectMapper,
			IdentityOutboxProperties properties) {
		this.outbox = outbox;
		this.client = client;
		this.objectMapper = objectMapper;
		this.properties = properties;
	}

	@Scheduled(
			fixedDelayString = "${aicc.identity.outbox.fixed-delay:10s}",
			initialDelayString = "${aicc.identity.outbox.fixed-delay:10s}")
	public void deliverPending() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		for (PendingEnvelope event : outbox.dueEnvelopes(now, EVENT_TYPES, properties.batchSize())) {
			OffsetDateTime claimTime = OffsetDateTime.now(ZoneOffset.UTC);
			if (!outbox.reserve(event.asPendingEvent(), claimTime, claimTime.plus(properties.leaseDuration()))) {
				continue;
			}
			deliver(event);
		}
	}

	private void deliver(PendingEnvelope event) {
		try {
			client.post()
					.uri("/internal/v1/identity-events")
					.header("X-Trace-Id", event.traceId() == null ? event.eventId() : event.traceId())
					.body(new Envelope(event.eventId(), event.eventType(), event.schemaVersion(),
							event.occurredAt(), event.aggregateId(), event.traceId(),
							objectMapper.readTree(event.payload())))
					.retrieve()
					.toBodilessEntity();
			outbox.markDelivered(event.asPendingEvent(), OffsetDateTime.now(ZoneOffset.UTC));
		} catch (RestClientResponseException rejected) {
			int status = rejected.getStatusCode().value();
			if (PERMANENT_REJECTIONS.contains(status)) {
				log.error("IDENTITY_OUTBOX_FAILED 프로필 이벤트가 거절돼 재시도를 멈춘다. eventId={}, status={}",
						event.eventId(), status);
				outbox.markFailed(event.asPendingEvent(), "HTTP " + status);
				return;
			}
			retry(event, "HTTP " + status);
		} catch (RuntimeException unavailable) {
			retry(event, unavailable.getClass().getSimpleName());
		}
	}

	private void retry(PendingEnvelope event, String reason) {
		int attempts = event.deliveryAttempts() + 1;
		int exponent = Math.min(Math.max(attempts - 1, 0), 20);
		Duration delay = properties.retryBaseDelay().multipliedBy(1L << exponent);
		if (delay.compareTo(properties.retryMaxDelay()) > 0) {
			delay = properties.retryMaxDelay();
		}
		log.warn("프로필 이벤트 전달 실패, 재시도한다. eventId={}, attempts={}, reason={}, retryIn={}",
				event.eventId(), attempts, reason, delay);
		outbox.retryAfter(event.asPendingEvent(), OffsetDateTime.now(ZoneOffset.UTC).plus(delay), reason);
	}

	/** 상위 설계 §6 envelope. payload 는 JSON 객체 그대로 싣는다 */
	record Envelope(String eventId, String eventType, int schemaVersion, OffsetDateTime occurredAt,
			String aggregateId, String traceId, JsonNode payload) {
	}
}
