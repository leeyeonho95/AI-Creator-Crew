package com.ssafy.aicc.admin.account;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.admin.account.AccountStatusOutbox.Intent;
import com.ssafy.aicc.common.trace.TraceIdContext;

/**
 * 제재가 정한 계정 상태를 Identity 내부 API({@code POST /internal/v1/users/{id}/status})로 보낸다(결정 #30).
 *
 * <p>Identity 가 받아들이면 DELIVERED, 영구히 받지 않을 요청(400 입력 오류·404 없는 사용자·409 갈 수 없는 전이, 예를 들어
 * 탈퇴 계정 복구)은 FAILED 로 닫는다. 그 밖(연결 실패·시간 초과·5xx·401 키 어긋남)은 10초부터 두 배씩 10분까지 늘려
 * 다시 보낸다 — 정지는 집행이라 포기하지 않는다. <b>한 프로세스에서만 켠다</b>(같은 사용자의 의도가 뒤섞여 도착하지
 * 않게 한 스레드가 번호 순서대로 보낸다).
 */
@Component
@ConditionalOnProperty(prefix = "aicc.sanction.account-status.remote", name = "enabled", havingValue = "true")
public class AccountStatusRelay {

	private static final Logger log = LoggerFactory.getLogger(AccountStatusRelay.class);

	private static final int BATCH = 20;
	private static final Duration LEASE = Duration.ofMinutes(1);
	private static final Duration FIRST_RETRY = Duration.ofSeconds(10);
	private static final Duration MAX_RETRY = Duration.ofMinutes(10);

	private final AccountStatusOutbox outbox;
	private final RestClient identity;
	private final Clock clock;

	AccountStatusRelay(
			AccountStatusOutbox outbox,
			@Value("${aicc.sanction.account-status.remote.identity-base-url}") URI baseUrl,
			@Value("${aicc.sanction.account-status.remote.internal-key:}") String key,
			@Value("${aicc.sanction.account-status.remote.connect-timeout:2s}") Duration connectTimeout,
			@Value("${aicc.sanction.account-status.remote.read-timeout:5s}") Duration readTimeout,
			Clock clock
	) {
		if (baseUrl == null || !("http".equalsIgnoreCase(baseUrl.getScheme())
				|| "https".equalsIgnoreCase(baseUrl.getScheme()))) {
			throw new IllegalStateException("IDENTITY_SERVICE_BASE_URL must be an HTTP(S) URL");
		}
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required to send account status");
		}
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		this.identity = RestClient.builder()
				.baseUrl(baseUrl.toString())
				.defaultHeader("X-Internal-Api-Key", key)
				.requestFactory(factory)
				.build();
		this.outbox = outbox;
		this.clock = clock;
	}

	@Scheduled(fixedDelayString = "${aicc.sanction.account-status.remote.fixed-delay:5s}",
			initialDelayString = "${aicc.sanction.account-status.remote.initial-delay:5s}")
	public int deliverDue() {
		List<Intent> due = outbox.claimDue(clock.instant(), BATCH, LEASE);
		due.forEach(this::deliver);
		return due.size();
	}

	private void deliver(Intent intent) {
		try {
			identity.post()
					.uri("/internal/v1/users/{userId}/status", intent.userId())
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.body(Map.of("status", intent.targetStatus(), "reason", intent.reason() == null ? "" : intent.reason()))
					.retrieve()
					.toBodilessEntity();
			outbox.delivered(intent.id(), clock.instant());
		} catch (RestClientResponseException rejected) {
			int status = rejected.getStatusCode().value();
			if (status == 400 || status == 404 || status == 409) {
				log.error("Identity 가 계정 상태 변경을 받지 않아 닫는다 userId={} target={} status={}",
						intent.userId(), intent.targetStatus(), status);
				outbox.failed(intent.id(), "HTTP " + status, clock.instant());
			} else {
				retryLater(intent, "HTTP " + status);
			}
		} catch (RuntimeException unavailable) {
			retryLater(intent, unavailable.getClass().getSimpleName());
		}
	}

	private void retryLater(Intent intent, String error) {
		int shift = Math.min(intent.attempts(), 10);
		Duration delay = FIRST_RETRY.multipliedBy(1L << shift);
		delay = delay.compareTo(MAX_RETRY) > 0 ? MAX_RETRY : delay;
		log.warn("계정 상태를 Identity 로 보내지 못해 {} 뒤에 다시 보낸다 userId={} reason={}", delay, intent.userId(), error);
		outbox.retryLater(intent.id(), error, clock.instant().plus(delay));
	}
}
