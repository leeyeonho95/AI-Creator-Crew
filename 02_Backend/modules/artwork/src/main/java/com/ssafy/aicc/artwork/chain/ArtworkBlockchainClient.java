package com.ssafy.aicc.artwork.chain;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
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
 * Artwork 가 쓰는 Blockchain Service 내부 API 두 개 — 프롬프트 구매 확인과 작품 등록 상태(결정 #36). 체인 확정 상태와 등록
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
