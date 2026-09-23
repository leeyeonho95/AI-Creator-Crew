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
 * 다시 보낸다 — 정지는 집행이라 포기하지 않는다.
 *
 * <p><b>relay 는 한 프로세스에서만 켠다</b>({@code relay-enabled}). 의도 기록({@code enabled})은 app 을 여러 대 띄워도
 * 모두 켜되, 보내기는 한 대만 한다 — 두 대가 같은 사용자의 정지·해제를 나눠 보내면 도착 순서가 뒤바뀌어 해제했는데 정지로
 * 끝날 수 있다. Identity 요청에 순서 값이 없어서다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.sanction.account-status.remote", name = {"enabled", "relay-enabled"},
		havingValue = "true")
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
			if (identityRejected(status, rejected.getResponseBodyAsString())) {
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

	/**
	 * Identity 컨트롤러가 "영구히 받지 않는다"고 답했는가. 상태 코드만 보지 않고 공통 오류 본문의 {@code code} 까지 본다 —
	 * 주소를 잘못 주거나 Identity 내부 API 가 꺼져 있을 때 나는 404(경로 없음. Spring 은 {@code RESOURCE_NOT_FOUND}, Gateway
	 * 는 HTML)를 "없는 사용자"로 읽고 정지를 영구히 버리면 안 된다(6단계 검증 🟠). 없는 사용자는 Identity 가 전용 코드
	 * {@code USER_NOT_FOUND} 로 답한다. 그 밖의 404 는 설정을 고칠 때까지 계속 다시 보낸다.
	 */
	private static boolean identityRejected(int status, String body) {
		String expected = switch (status) {
			case 400 -> "\"VALIDATION_FAILED\"";
			case 404 -> "\"USER_NOT_FOUND\"";
			case 409 -> "\"CONFLICT\"";
			default -> null;
		};
		return expected != null && body != null && body.replace(" ", "").contains("\"code\":" + expected);
	}

	private void retryLater(Intent intent, String error) {
		int shift = Math.min(intent.attempts(), 10);
		Duration delay = FIRST_RETRY.multipliedBy(1L << shift);
		delay = delay.compareTo(MAX_RETRY) > 0 ? MAX_RETRY : delay;
		log.warn("계정 상태를 Identity 로 보내지 못해 {} 뒤에 다시 보낸다 userId={} reason={}", delay, intent.userId(), error);
		outbox.retryLater(intent.id(), error, clock.instant().plus(delay));
	}
}
