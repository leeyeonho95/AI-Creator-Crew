package com.ssafy.aicc.identity.outbox;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.error.PermanentRejections;
import com.ssafy.aicc.identity.outbox.IdentityOutbox.PendingEnvelope;

/**
 * {@code identity.user-created.v1}·{@code identity.profile-changed.v1} 을 사용자 읽기 모델들로 보낸다
 * ({@code features/identity/msa-identity-service.md} §6.2, §6.3 B2). 수신처(app 의 {@code user_profiles},
 * artwork-service 의 {@code creator_profiles} 등)마다 따로 보내고 따로 재시도한다 — 전달 상태는
 * {@code identity_profile_deliveries}(V39)에 수신처별로 적고, 모두 끝나면 outbox 행을 닫는다.
 *
 * <p>받는 쪽({@code POST /internal/v1/identity-events})은 {@code eventId} 로 중복을 거르고 버전이 낮은 것을
 * 버린다. 그래서 timeout 뒤 같은 이벤트를 다시 보내도 안전하다. 오류 분류는 {@link WalletLinkedRelay} 와 같다 —
 * 받는 쪽이 업무상 영구 거절로 확인된 오류 코드를 줄 때만 FAILED, 404 를 비롯한 나머지는 두 배씩 늘리는 간격으로 재시도한다.
 *
 * <p>받는 쪽을 기다리는 동안 DB 트랜잭션을 열지 않는다.
 */
class ProfileEventRelay {

	private static final Logger log = LoggerFactory.getLogger(ProfileEventRelay.class);
	/**
	 * 업무상 영구 거절로 확인된 응답만 FAILED 다 — 이벤트 수신부({@code /internal/v1/identity-events})는 잘못된 이벤트에 400
	 * {@code VALIDATION_FAILED}, 읽을 수 없는 본문에 400 {@code INVALID_REQUEST} 를 준다. 404(수신 경로가 없거나 배포 중)를 비롯해
	 * 그 밖은 모두 다시 보낸다({@link PermanentRejections}).
	 */
	private static final Map<Integer, Set<String>> PERMANENT_REJECTIONS =
			Map.of(400, Set.of("VALIDATION_FAILED", "INVALID_REQUEST"));
	private static final List<String> EVENT_TYPES = List.of(IdentityOutbox.USER_CREATED, IdentityOutbox.PROFILE_CHANGED);

	private final IdentityOutbox outbox;
	private final Map<String, RestClient> clients;
	private final List<String> consumers;
	private final ObjectMapper objectMapper;
	private final IdentityOutboxProperties properties;

	/** @param clients 수신처 이름 → 그 수신처 base URL 의 클라이언트. 이름은 전달 상태 표의 {@code consumer} 다 */
	ProfileEventRelay(IdentityOutbox outbox, Map<String, RestClient> clients, ObjectMapper objectMapper,
			IdentityOutboxProperties properties) {
		this.outbox = outbox;
		this.clients = Map.copyOf(clients);
		this.consumers = clients.keySet().stream().sorted().toList();
		this.objectMapper = objectMapper;
		this.properties = properties;
	}

	@Scheduled(
			fixedDelayString = "${aicc.identity.outbox.fixed-delay:10s}",
			initialDelayString = "${aicc.identity.outbox.fixed-delay:10s}")
	public void deliverPending() {
		for (String consumer : consumers) {
			OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
			for (PendingEnvelope event : outbox.dueProfileDeliveries(consumer, now, EVENT_TYPES,
					properties.batchSize())) {
				OffsetDateTime claimTime = OffsetDateTime.now(ZoneOffset.UTC);
				if (!outbox.reserveDelivery(event, consumer, claimTime,
						claimTime.plus(properties.leaseDuration()))) {
					continue;
				}
				deliver(consumer, event);
			}
		}
		outbox.closeProfileEvents(consumers, EVENT_TYPES);
	}

	private void deliver(String consumer, PendingEnvelope event) {
		try {
			clients.get(consumer).post()
					.uri("/internal/v1/identity-events")
					.header("X-Trace-Id", event.traceId() == null ? event.eventId() : event.traceId())
					.body(new Envelope(event.eventId(), event.eventType(), event.schemaVersion(),
							event.occurredAt(), event.aggregateId(), event.traceId(),
							objectMapper.readTree(event.payload())))
					.retrieve()
					.toBodilessEntity();
			outbox.markDeliveryDelivered(event, consumer, OffsetDateTime.now(ZoneOffset.UTC));
		} catch (RestClientResponseException rejected) {
			int status = rejected.getStatusCode().value();
			if (PermanentRejections.isPermanent(rejected, PERMANENT_REJECTIONS)) {
				log.error("IDENTITY_OUTBOX_FAILED 프로필 이벤트가 거절돼 재시도를 멈춘다. eventId={}, consumer={}, status={}",
						event.eventId(), consumer, status);
				outbox.markDeliveryFailed(event, consumer, "HTTP " + status + " " + PermanentRejections.code(rejected));
				return;
			}
			retry(consumer, event, "HTTP " + status + " " + PermanentRejections.code(rejected));
		} catch (RuntimeException unavailable) {
			retry(consumer, event, unavailable.getClass().getSimpleName());
		}
	}

	private void retry(String consumer, PendingEnvelope event, String reason) {
		int attempts = event.deliveryAttempts() + 1;
		int exponent = Math.min(Math.max(attempts - 1, 0), 20);
		Duration delay = properties.retryBaseDelay().multipliedBy(1L << exponent);
		if (delay.compareTo(properties.retryMaxDelay()) > 0) {
			delay = properties.retryMaxDelay();
		}
		log.warn("프로필 이벤트 전달 실패, 재시도한다. eventId={}, consumer={}, attempts={}, reason={}, retryIn={}",
				event.eventId(), consumer, attempts, reason, delay);
		outbox.retryDeliveryAfter(event, consumer, OffsetDateTime.now(ZoneOffset.UTC).plus(delay), reason);
	}

	/** 상위 설계 §6 envelope. payload 는 JSON 객체 그대로 싣는다 */
	record Envelope(String eventId, String eventType, int schemaVersion, OffsetDateTime occurredAt,
			String aggregateId, String traceId, JsonNode payload) {
	}
}
