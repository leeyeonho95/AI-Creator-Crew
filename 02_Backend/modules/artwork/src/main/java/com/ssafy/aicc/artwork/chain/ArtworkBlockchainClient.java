package com.ssafy.aicc.artwork.chain;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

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
 * Artwork 가 쓰는 Blockchain Service 내부 API — 프롬프트 구매 확인, 작품 등록 상태(결정 #36), 작품 등록 요청(6단계 정책 1). 체인 확정 상태와 등록
 * 요청의 정본은 Blockchain Service 다. Artwork 는 확인 결과를 보관하거나(열람권) 화면에 조립만 한다(출처). app 의
 * {@code BlockchainRemoteClient} 중 이 두 호출만 Artwork 가 가진다 — artwork-service 는 app 코드를 싣지 않는다. 설정 키와 오류
 * 변환은 그 클라이언트와 같다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
public class ArtworkBlockchainClient {

	private static final ParameterizedTypeReference<ApiResponse<PromptAccess>> ACCESS_TYPE =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<WorkRegistration>> REGISTRATION_TYPE =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<Map<String, Object>>> ANY_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;

	ArtworkBlockchainClient(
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
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		this.client = RestClient.builder()
				.baseUrl(baseUrl.toString())
				.defaultHeader("X-Internal-Api-Key", key)
				.requestFactory(factory)
				.build();
	}

	/**
	 * @return 체인에서 이 지갑이 이 작품의 프롬프트를 샀으면 true
	 * @throws BusinessException 입력이 틀렸으면 400, 확인할 수 없으면 503
	 */
	public boolean promptHasAccess(long artworkId, String buyerAddress) {
		try {
			ApiResponse<PromptAccess> response = client.get()
					.uri(builder -> builder.path("/internal/v1/prompt-unlocks/{artworkId}/access")
							.queryParam("buyerAddress", buyerAddress)
							.build(artworkId))
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve()
					.body(ACCESS_TYPE);
			if (response == null || response.data() == null) {
				throw purchaseUnavailable();
			}
			return response.data().hasAccess();
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 400) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "구매를 확인하지 못했습니다.");
			}
			throw purchaseUnavailable();
		} catch (RestClientException exception) {
			throw purchaseUnavailable();
		}
	}

	/**
	 * @return 등록 요청이 없으면 비어 있다
	 * @throws BusinessException 확인할 수 없으면 503
	 */
	public Optional<WorkRegistration> workRegistration(long artworkId) {
		try {
			ApiResponse<WorkRegistration> response = client.get()
					.uri("/internal/v1/work-registrations/{artworkId}", artworkId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve()
					.body(REGISTRATION_TYPE);
			if (response == null || response.data() == null
					|| response.data().requestId() == null || response.data().requestId().isBlank()
					|| response.data().status() == null || response.data().status().isBlank()) {
				throw unavailable();
			}
			return Optional.of(response.data());
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 404) {
				return Optional.empty();
			}
			throw unavailable();
		} catch (RestClientException exception) {
			throw unavailable();
		}
	}

	/**
	 * 온체인 작품 등록을 요청한다. 요청 번호는 Blockchain Service 가 작품 번호로 정한다 — 같은 작품을 다시 보내도 요청은 하나다
	 * (시간 초과 뒤 다시 보내도 안전하다).
	 *
	 * @throws BusinessException 같은 작품에 다른 값이면 409 {@code CONFLICT}, 입력이 틀렸으면 400, 그 밖은 503
	 */
	public RegistrationRequest registerWork(com.ssafy.aicc.artwork.registration.WorkRegistrationRequest request) {
		ApiResponse<Map<String, Object>> response;
		try {
			response = client.post()
					.uri("/internal/v1/work-registrations")
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.body(request)
					.retrieve()
					.body(ANY_TYPE);
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 409) {
				throw new BusinessException(CommonErrorCode.CONFLICT, "같은 작품에 다른 등록 요청 값이 전달되었습니다.");
			}
			if (exception.getStatusCode().value() == 400) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			throw unavailable();
		} catch (RestClientException exception) {
			throw unavailable();
		}
		if (response == null || response.data() == null || response.data().get("requestId") == null) {
			throw unavailable();
		}
		return new RegistrationRequest(String.valueOf(response.data().get("requestId")),
				String.valueOf(response.data().get("status")), Boolean.TRUE.equals(response.data().get("created")));
	}

	/** @param created 이번 호출로 새로 만들어졌으면 true(같은 작품을 다시 보냈으면 false) */
	public record RegistrationRequest(String requestId, String status, boolean created) {
	}

	private static BusinessException purchaseUnavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 구매를 확인할 수 없습니다.");
	}

	private static BusinessException unavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
	}

	private record PromptAccess(boolean hasAccess) {
	}

	public record WorkRegistration(
			String requestId, String status, String contentHash, String metadataHash, String metadataUri,
			String txHash, String contractAddress, Long blockNumber, int confirmationCount) {
	}
}
