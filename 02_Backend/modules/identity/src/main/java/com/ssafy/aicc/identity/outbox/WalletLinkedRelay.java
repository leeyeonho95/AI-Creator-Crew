package com.ssafy.aicc.identity.outbox;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.common.error.PermanentRejections;
import com.ssafy.aicc.identity.outbox.IdentityOutbox.PendingEvent;

/**
 * 지갑 연결 이벤트를 가입 보상 요청으로 전달한다.
 *
 * <p>오류는 둘로 나눈다({@code features/identity/msa-identity-service.md} §6.3 B3).
 * <ul>
 *   <li><b>그만둔다</b> — 400 {@code VALIDATION_FAILED}·{@code INVALID_REQUEST}, 409 {@code IDEMPOTENCY_CONFLICT}. 요청 자체가
 *       잘못됐거나 같은 지갑에 다른 요청이 이미 있다. 다시 보내도 같은 답이 온다. FAILED 로 두고 {@code IDENTITY_OUTBOX_FAILED}
 *       로그를 남긴다. 상태 코드만 같고 오류 코드가 다르면(프록시가 낸 400 등) 그만두지 않는다</li>
 *   <li><b>다시 보낸다</b> — 그 밖의 전부(연결 실패·timeout·5xx·404·401·403·429). 404 는 수신 경로가 없거나 배포 중이라
 *       기다리면 풀린다. 401·403 은 키 설정 문제라
 *       설정을 고치면 풀린다. 간격을 두 배씩 늘려 {@code retryMaxDelay} 에서 멈춘다</li>
 * </ul>
 *
 * <p>Blockchain Service 를 기다리는 동안 DB 트랜잭션을 열지 않는다.
 */
class WalletLinkedRelay {

	private static final Logger log = LoggerFactory.getLogger(WalletLinkedRelay.class);
	/**
	 * 업무상 영구 거절로 확인된 응답만 FAILED 다 — Blockchain Service 의 {@code POST /internal/v1/rewards/signup} 은 잘못된 요청에
	 * 400 {@code VALIDATION_FAILED}, 같은 요청 번호에 다른 값이면 409 {@code IDEMPOTENCY_CONFLICT} 를 준다. 404 를 비롯해 그 밖은 모두
	 * 다시 보낸다({@link PermanentRejections}).
	 */
	private static final Map<Integer, Set<String>> PERMANENT_REJECTIONS = Map.of(
			400, Set.of("VALIDATION_FAILED", "INVALID_REQUEST"),
			409, Set.of("IDEMPOTENCY_CONFLICT"));

	private final IdentityOutbox outbox;
	private final SignupRewardClient client;
	private final IdentityOutboxProperties properties;

	WalletLinkedRelay(IdentityOutbox outbox, SignupRewardClient client, IdentityOutboxProperties properties) {
		this.outbox = outbox;
		this.client = client;
		this.properties = properties;
	}

	@Scheduled(
			fixedDelayString = "${aicc.identity.outbox.fixed-delay:10s}",
			initialDelayString = "${aicc.identity.outbox.fixed-delay:10s}")
	public void deliverPending() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		for (PendingEvent event : outbox.due(now, IdentityOutbox.WALLET_LINKED, properties.batchSize())) {
			OffsetDateTime claimTime = OffsetDateTime.now(ZoneOffset.UTC);
			if (!outbox.reserve(event, claimTime, claimTime.plus(properties.leaseDuration()))) {
				continue;
			}
			deliver(event);
		}
	}

	private void deliver(PendingEvent event) {
		try {
			client.deliver(event);
			outbox.markDelivered(event, OffsetDateTime.now(ZoneOffset.UTC));
		} catch (RestClientResponseException rejected) {
			int status = rejected.getStatusCode().value();
			if (PermanentRejections.isPermanent(rejected, PERMANENT_REJECTIONS)) {
				log.error("IDENTITY_OUTBOX_FAILED 가입 보상 요청이 거절돼 재시도를 멈춘다. eventId={}, status={}",
						event.eventId(), status);
				outbox.markFailed(event, "HTTP " + status);
				return;
			}
			retry(event, "HTTP " + status);
		} catch (RuntimeException unavailable) {
			retry(event, unavailable.getClass().getSimpleName());
		}
	}

	private void retry(PendingEvent event, String reason) {
		int attempts = event.deliveryAttempts() + 1;
		Duration delay = backoff(attempts);
		log.warn("가입 보상 요청 전달 실패, 재시도한다. eventId={}, attempts={}, reason={}, retryIn={}",
				event.eventId(), attempts, reason, delay);
		outbox.retryAfter(event, OffsetDateTime.now(ZoneOffset.UTC).plus(delay), reason);
	}

	/** 첫 재시도는 base, 이후 두 배씩. 넘치지 않게 지수를 제한한다 */
	Duration backoff(int attempts) {
		int exponent = Math.min(Math.max(attempts - 1, 0), 20);
		Duration delay = properties.retryBaseDelay().multipliedBy(1L << exponent);
		return delay.compareTo(properties.retryMaxDelay()) > 0 ? properties.retryMaxDelay() : delay;
	}
}
