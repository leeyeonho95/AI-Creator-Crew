package com.ssafy.aicc.artwork.outbox;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.artwork.outbox.ArtworkOutbox.Envelope;
import com.ssafy.aicc.common.artwork.LocalArtworkEventSink;
import com.ssafy.aicc.common.error.PermanentRejections;

/**
 * {@code artwork.*} 이벤트를 받는 쪽(Evaluation 후보 읽기 모델)으로 보낸다(MSA 4단계, 상위 설계 §6.3 B2).
 *
 * <p><b>받는 쪽이 같은 프로세스면</b>({@link LocalArtworkEventSink} 가 있고 주소가 비어 있으면) HTTP 없이 한
 * 트랜잭션에서 반영하고 행을 닫는다 — app 단독 배포의 길이다. <b>떨어져 있으면</b>
 * {@code POST <base>/internal/v1/artwork-events} 로 보낸다. 오류 분류는 Identity relay 와 같다 — 업무상 영구 거절로
 * 확인된 오류 코드만 FAILED, 404 를 비롯한 나머지는 두 배씩 늘리는 간격으로 재시도한다. 받는 쪽은 {@code eventId} 로 중복을
 * 거르고 버전이 낮은 것을 버린다. 받는 쪽을 기다리는 동안 DB 트랜잭션을 열지 않는다.
 */
class ArtworkEventRelay {

	private static final Logger log = LoggerFactory.getLogger(ArtworkEventRelay.class);
	/**
	 * 업무상 영구 거절로 확인된 응답만 FAILED 다 — 이벤트 수신부({@code /internal/v1/artwork-events})는 잘못된 이벤트에 400
	 * {@code VALIDATION_FAILED}, 읽을 수 없는 본문에 400 {@code INVALID_REQUEST} 를 준다. 404(수신 경로가 없거나 배포 중)를 비롯해
	 * 그 밖은 모두 다시 보낸다({@link PermanentRejections}).
	 */
	private static final Map<Integer, Set<String>> PERMANENT_REJECTIONS =
			Map.of(400, Set.of("VALIDATION_FAILED", "INVALID_REQUEST"));

	private final ArtworkOutbox outbox;
	private final ArtworkOutboxProperties properties;
	private final ObjectMapper objectMapper;
	/** HTTP 로 보낼 때만 있다 */
	private final RestClient client;
	/** 같은 프로세스로 보낼 때만 있다 */
	private final List<LocalArtworkEventSink> localSinks;
	private final TransactionTemplate transaction;

	ArtworkEventRelay(ArtworkOutbox outbox, ArtworkOutboxProperties properties, ObjectMapper objectMapper,
			RestClient client, List<LocalArtworkEventSink> localSinks, TransactionTemplate transaction) {
		this.outbox = outbox;
		this.properties = properties;
		this.objectMapper = objectMapper;
		this.client = client;
		this.localSinks = List.copyOf(localSinks);
		this.transaction = transaction;
	}

	@Scheduled(
			fixedDelayString = "${aicc.artwork.outbox.fixed-delay:2s}",
			initialDelayString = "${aicc.artwork.outbox.fixed-delay:2s}")
	public void deliverPending() {
		if (client == null) {
			deliverLocally();
		} else {
			deliverRemotely();
		}
	}

	private void deliverLocally() {
		transaction.executeWithoutResult(status -> {
			for (Envelope event : outbox.lockPending(properties.batchSize())) {
				boolean accepted = true;
				for (LocalArtworkEventSink sink : localSinks) {
					accepted &= sink.accept(event.eventId(), event.eventType(), event.payload());
				}
				if (accepted) {
					outbox.markDelivered(event.id(), event.deliveryAttempts());
				} else {
					log.error("ARTWORK_OUTBOX_FAILED 읽기 모델이 작품 이벤트를 거절했다. eventId={}", event.eventId());
					outbox.markFailed(event.id(), event.deliveryAttempts(), "rejected by local read model");
				}
			}
		});
	}

	private void deliverRemotely() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		for (Envelope event : outbox.due(now, properties.batchSize())) {
			OffsetDateTime claimTime = OffsetDateTime.now(ZoneOffset.UTC);
			if (!outbox.reserve(event, claimTime, claimTime.plus(properties.leaseDuration()))) {
				continue;
			}
			send(event);
		}
	}

	private void send(Envelope event) {
		int attempts = event.deliveryAttempts() + 1;
		try {
			client.post()
					.uri("/internal/v1/artwork-events")
					.header("X-Trace-Id", event.traceId() == null ? event.eventId() : event.traceId())
					.body(new WireEnvelope(event.eventId(), event.eventType(), event.schemaVersion(),
							event.occurredAt(), event.aggregateId(), event.traceId(),
							objectMapper.readTree(event.payload())))
					.retrieve()
					.toBodilessEntity();
			outbox.markDelivered(event.id(), attempts);
		} catch (RestClientResponseException rejected) {
			int status = rejected.getStatusCode().value();
			if (PermanentRejections.isPermanent(rejected, PERMANENT_REJECTIONS)) {
				log.error("ARTWORK_OUTBOX_FAILED 작품 이벤트가 거절돼 재시도를 멈춘다. eventId={}, status={}",
						event.eventId(), status);
				outbox.markFailed(event.id(), attempts, "HTTP " + status);
				return;
			}
			retry(event, attempts, "HTTP " + status);
		} catch (RuntimeException unavailable) {
			retry(event, attempts, unavailable.getClass().getSimpleName());
		}
	}

	private void retry(Envelope event, int attempts, String reason) {
		int exponent = Math.min(Math.max(attempts - 1, 0), 20);
		Duration delay = properties.retryBaseDelay().multipliedBy(1L << exponent);
		if (delay.compareTo(properties.retryMaxDelay()) > 0) {
			delay = properties.retryMaxDelay();
		}
		log.warn("작품 이벤트 전달 실패, 재시도한다. eventId={}, attempts={}, reason={}, retryIn={}",
				event.eventId(), attempts, reason, delay);
		outbox.retryAfter(event.id(), attempts, OffsetDateTime.now(ZoneOffset.UTC).plus(delay), reason);
	}

	/** 상위 설계 §6 envelope. payload 는 JSON 객체 그대로 싣는다 */
	record WireEnvelope(String eventId, String eventType, int schemaVersion, OffsetDateTime occurredAt,
			String aggregateId, String traceId, JsonNode payload) {
	}
}
