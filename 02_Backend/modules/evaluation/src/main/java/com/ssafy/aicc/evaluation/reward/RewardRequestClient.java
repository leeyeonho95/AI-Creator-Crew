package com.ssafy.aicc.evaluation.reward;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;

/**
 * 투표·게임 보상 요청을 Blockchain Service 내부 API 로 넘긴다(MSA 4단계, 상위 설계 §9 단계 4 "보상은 Blockchain Service
 * 내부 API 로 요청한다"). app 의 {@code BlockchainRemoteClient} 중 보상 두 호출만 Evaluation 이 가진다 — evaluation-service
 * 는 app 코드를 싣지 않는다. 설정 키와 오류 변환은 그 클라이언트와 같다: 409 는 같은 청구 번호에 다른 값, 400 은 입력
 * 오류, 나머지(연결 실패·timeout·5xx·이상한 응답)는 503. timeout 뒤에도 원격이 이미 저장했을 수 있으니 부른 쪽은 같은
 * 청구 번호·값으로만 다시 보낸다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
public class RewardRequestClient {

	private static final ParameterizedTypeReference<ApiResponse<RewardRequest>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;

	RewardRequestClient(
			@Value("${aicc.blockchain.remote.base-url}") URI baseUrl,
			@Value("${aicc.blockchain.remote.internal-key:}") String key,
			@Value("${aicc.blockchain.remote.connect-timeout:2s}") Duration connectTimeout,
			@Value("${aicc.blockchain.remote.read-timeout:10s}") Duration readTimeout
	) {
		if (baseUrl == null || !("http".equalsIgnoreCase(baseUrl.getScheme())
				|| "https".equalsIgnoreCase(baseUrl.getScheme()))) {
			throw new IllegalStateException("BLOCKCHAIN_SERVICE_BASE_URL must be an HTTP(S) URL");
		}
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required in remote blockchain mode");
		}
		if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()
				|| readTimeout == null || readTimeout.isZero() || readTimeout.isNegative()) {
			throw new IllegalStateException("BLOCKCHAIN_SERVICE_*_TIMEOUT must be greater than zero");
		}
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		this.client = RestClient.builder()
				.baseUrl(baseUrl.toString())
				.defaultHeader("X-Internal-Api-Key", key)
				.requestFactory(factory)
				.build();
	}

	public RewardRequest session(long claimId, long userId, String walletAddress, int completedPairs) {
		return post("/internal/v1/rewards/sessions", new SessionRequest(claimId, userId, walletAddress, completedPairs));
	}

	public RewardRequest game(long claimId, long userId, String walletAddress, int amountTokens) {
		return post("/internal/v1/rewards/games", new GameRequest(claimId, userId, walletAddress, amountTokens));
	}

	/**
	 * 청구가 Blockchain Service 에 이미 있는지 본다(운영 재처리, 결정 #33). 요청 ID 는 {@code reward:session:<claimId>}·
	 * {@code reward:game:<claimId>} 로 정해져 있다.
	 *
	 * @return 없으면 비어 있다. 경로가 없어서 난 404 와 구별되지 않지만, 잘못 판단해 다시 보내도 같은 청구 ID 가 Blockchain
	 *         Service 의 멱등 키라 한 번만 지급된다
	 */
	public java.util.Optional<RewardRequest> find(String requestId) {
		try {
			ApiResponse<RewardRequest> response = client.get()
					.uri("/internal/v1/requests/{requestId}", requestId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve()
					.body(RESPONSE_TYPE);
			if (response == null || response.data() == null || response.data().status() == null) {
				throw unavailable();
			}
			return java.util.Optional.of(response.data());
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 404
					&& exception.getResponseBodyAsString().replace(" ", "").contains("\"code\":\"RESOURCE_NOT_FOUND\"")) {
				return java.util.Optional.empty();
			}
			throw unavailable();
		} catch (RestClientException exception) {
			throw unavailable();
		}
	}

	private RewardRequest post(String path, Object body) {
		ApiResponse<RewardRequest> response;
		try {
			response = client.post()
					.uri(path)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.body(body)
					.retrieve()
					.body(RESPONSE_TYPE);
		} catch (RestClientResponseException exception) {
			// 상태 코드만 보지 않고 Blockchain Service 오류 본문의 code 까지 본다(결정 #33). 경로 없음·Gateway 의 400·409 는
			// 같은 청구로 다시 보내면 풀릴 수 있으니 일시 장애로 본다
			int status = exception.getStatusCode().value();
			String errorBody = exception.getResponseBodyAsString().replace(" ", "");
			if (status == 409 && errorBody.contains("\"code\":\"IDEMPOTENCY_CONFLICT\"")) {
				throw new BusinessException(CommonErrorCode.CONFLICT,
						"같은 업무 식별자에 다른 요청 값이 전달되었습니다.");
			}
			if (status == 400 && errorBody.contains("\"code\":\"VALIDATION_FAILED\"")) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			throw unavailable();
		} catch (RestClientException exception) {
			throw unavailable();
		}
		if (response == null || response.data() == null || response.data().requestId() == null
				|| response.data().requestId().isBlank() || response.data().status() == null) {
			throw unavailable();
		}
		return switch (response.data().status()) {
			case "REQUESTED", "SUBMITTING", "SUBMITTED", "CONFIRMING", "CONFIRMED",
					"UNKNOWN", "REJECTED", "VOIDED" -> response.data();
			default -> throw unavailable();
		};
	}

	private static BusinessException unavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
	}

	private record SessionRequest(long claimId, long userId, String walletAddress, int completedPairs) {
	}

	private record GameRequest(long claimId, long userId, String walletAddress, int amountTokens) {
	}

	/** Blockchain Service 요청 상태 중 보상 판정에 쓰는 칸 */
	public record RewardRequest(String requestId, String status, String errorCode) {
	}
}
