package com.ssafy.aicc.identity.outbox;

import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.identity.outbox.IdentityOutbox.PendingEvent;
import com.ssafy.aicc.identity.outbox.IdentityOutbox.WalletLinkedPayload;

/**
 * {@code identity.wallet-linked.v1} 을 Blockchain Service 의 가입 보상 요청으로 보낸다.
 *
 * <p>수신부 {@code POST /internal/v1/rewards/signup} 은 멱등이다. 요청 ID 가 정규화된 지갑 주소로
 * 정해지고, 이미 저장된 요청을 다시 보내면 {@code 200 created:false} 다. 그래서 timeout 뒤 재전달이
 * 안전하다({@code features/identity/msa-identity-service.md} §6.3 B3).
 */
class SignupRewardClient {

	private final RestClient client;
	private final ObjectMapper objectMapper;

	SignupRewardClient(RestClient client, ObjectMapper objectMapper) {
		this.client = client;
		this.objectMapper = objectMapper;
	}

	/**
	 * 2xx 로 끝나면 Blockchain Service 가 요청을 저장했다는 뜻이다. 체인 지급 확정과는 다르다.
	 *
	 * @throws org.springframework.web.client.RestClientResponseException 수신부가 오류로 답함
	 * @throws org.springframework.web.client.ResourceAccessException    연결 실패·timeout
	 */
	void deliver(PendingEvent event) {
		WalletLinkedPayload linked = objectMapper.readValue(event.payload(), WalletLinkedPayload.class);
		client.post()
				.uri("/internal/v1/rewards/signup")
				.header("X-Trace-Id", event.traceId() == null ? event.eventId() : event.traceId())
				.body(new SignupRewardBody(linked.userId(), linked.walletAddress()))
				.retrieve()
				.toBodilessEntity();
	}

	private record SignupRewardBody(long userId, String walletAddress) {
	}
}
