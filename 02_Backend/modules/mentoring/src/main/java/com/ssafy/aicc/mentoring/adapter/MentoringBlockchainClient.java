package com.ssafy.aicc.mentoring.adapter;

import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.OffsetDateTime;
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
 * Mentoring 이 쓰는 Blockchain Service 내부 API — 예치·반환 영수증 확인, 지급·반환 요청, 요청 상태 조회(6단계 정책 2). app 의
 * {@code BlockchainRemoteClient} 에 있던 멘토링 호출을 Mentoring 이 가진다 — mentoring-service 는 app 코드를 싣지 않는다(Studio 의
 * {@code StudioBlockchainClient} 와 같은 방식). 설정 키와 오류 변환은 그 클라이언트와 같다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
public class MentoringBlockchainClient {

	private static final ParameterizedTypeReference<ApiResponse<RequestSnapshot>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<MentoringEscrowSnapshot>> MENTORING_ESCROW_TYPE =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<MentoringDeclineSnapshot>> MENTORING_DECLINE_TYPE =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<ReprocessSnapshot>> REPROCESS_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;

	MentoringBlockchainClient(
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

	public RequestSnapshot releaseMentoring(long threadId, long escrowRequestId) {
		return post("/internal/v1/mentorings/releases", new MentoringReleaseRequest(threadId, escrowRequestId));
	}

	public RequestSnapshot refundMentoring(long threadId, long escrowRequestId) {
		return post("/internal/v1/mentorings/refunds", new MentoringRefundRequest(threadId, escrowRequestId));
	}

	/**
	 * 운영 재처리(6단계 정책 9). Blockchain Service 가 체인의 에스크로 상태를 먼저 대조하고 미지급일 때만 같은 요청을 다시 연다.
	 *
	 * @param release true 면 답변 지급, false 면 기한 반환
	 * @throws BusinessException 체인·Blockchain Service 를 확인할 수 없으면 503. 대개 아무것도 바뀌지 않았지만, 응답이 늦었을 뿐
	 *                           Blockchain 은 다시 열었을 수 있다 — 다시 누르면 NOT_FAILED 로 확인된다
	 */
	public ReprocessSnapshot reprocess(boolean release, long escrowRequestId, String operator) {
		try {
			ApiResponse<ReprocessSnapshot> response = client.post()
					.uri("/internal/v1/mentorings/{kind}/{id}/reprocess", release ? "releases" : "refunds", escrowRequestId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.body(new ReprocessRequest(operator))
					.retrieve()
					.body(REPROCESS_TYPE);
			if (response == null || response.data() == null || response.data().outcome() == null) {
				throw unavailable();
			}
			return response.data();
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 400) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			throw unavailable();
		} catch (RestClientException exception) {
			throw unavailable();
		}
	}

	/** 요청 하나의 현재 상태. 없으면 비어 있다 */
	public Optional<RequestSnapshot> request(String requestId) {
		try {
			ApiResponse<RequestSnapshot> response = client.get()
					.uri("/internal/v1/requests/{requestId}", requestId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve().body(RESPONSE_TYPE);
			return Optional.of(requireRequest(response));
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 404) {
				return Optional.empty();
			}
			throw unavailable();
		} catch (RestClientException exception) {
			throw unavailable();
		}
	}

	public MentoringEscrowSnapshot verifyMentoringEscrow(String txHash, String menteeAddress, String mentorAddress) {
		try {
			ApiResponse<MentoringEscrowSnapshot> response = client.get()
					.uri(builder -> builder.path("/internal/v1/receipts/{txHash}/mentoring-escrow")
							.queryParam("menteeAddress", menteeAddress)
							.queryParam("mentorAddress", mentorAddress)
							.build(txHash))
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve()
					.body(MENTORING_ESCROW_TYPE);
			if (response == null || response.data() == null) {
				throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
						"지금은 예치를 확인할 수 없습니다.");
			}
			MentoringEscrowSnapshot snapshot = response.data();
			if ("PENDING".equals(snapshot.status())) {
				throw new BusinessException(CommonErrorCode.CONFLICT, "예치가 아직 확인되지 않았습니다.");
			}
			if (!"CONFIRMED".equals(snapshot.status()) || snapshot.requestId() == null
					|| !snapshot.requestId().matches("^[0-9]{1,78}$")
					|| new BigInteger(snapshot.requestId()).signum() <= 0
					|| snapshot.styleId() == null || snapshot.price() == null || snapshot.price() <= 0) {
				throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
						"Blockchain Service returned an invalid mentoring escrow response");
			}
			return snapshot;
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 400) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "예치 영수증을 확인하지 못했습니다.");
			}
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 예치를 확인할 수 없습니다.");
		} catch (RestClientException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 예치를 확인할 수 없습니다.");
		}
	}

	public void verifyMentoringDecline(String txHash, String requestId) {
		try {
			ApiResponse<MentoringDeclineSnapshot> response = client.get()
					.uri(builder -> builder.path("/internal/v1/receipts/{txHash}/mentoring-decline")
							.queryParam("requestId", requestId)
							.build(txHash))
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve()
					.body(MENTORING_DECLINE_TYPE);
			if (response == null || response.data() == null) {
				throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
						"지금은 반환을 확인할 수 없습니다.");
			}
			String status = response.data().status();
			if ("PENDING".equals(status)) {
				throw new BusinessException(CommonErrorCode.CONFLICT, "반환이 아직 확인되지 않았습니다.");
			}
			if (!"CONFIRMED".equals(status)) {
				throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
						"Blockchain Service returned an invalid mentoring decline response");
			}
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 400) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "반환 영수증을 확인하지 못했습니다.");
			}
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 반환을 확인할 수 없습니다.");
		} catch (RestClientException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 반환을 확인할 수 없습니다.");
		}
	}

	private RequestSnapshot post(String path, Object body) {
		ApiResponse<RequestSnapshot> response;
		try {
			response = client.post()
					.uri(path)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.body(body)
					.retrieve()
					.body(RESPONSE_TYPE);
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 409) {
				throw new BusinessException(CommonErrorCode.CONFLICT, "같은 업무 식별자에 다른 요청 값이 전달되었습니다.");
			}
			if (exception.getStatusCode().value() == 400) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			throw unavailable();
		} catch (RestClientException exception) {
			// 원격이 결정적 요청을 저장한 뒤에 시간이 초과될 수 있다. 다시 부를 때 다른 번호·값을 만들면 안 된다
			throw unavailable();
		}
		return requireRequest(response);
	}

	private static RequestSnapshot requireRequest(ApiResponse<RequestSnapshot> response) {
		if (response == null || response.data() == null || response.data().requestId() == null
				|| response.data().requestId().isBlank() || response.data().status() == null) {
			throw unavailable();
		}
		switch (response.data().status()) {
			case "REQUESTED", "SUBMITTING", "SUBMITTED", "CONFIRMING", "CONFIRMED",
					"UNKNOWN", "REJECTED", "VOIDED" -> {
				return response.data();
			}
			default -> throw unavailable();
		}
	}

	private static BusinessException unavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
	}

	private record MentoringReleaseRequest(long threadId, long escrowRequestId) {
	}

	private record MentoringRefundRequest(long threadId, long escrowRequestId) {
	}

	public record RequestSnapshot(
			String requestId,
			String type,
			String referenceType,
			String referenceId,
			String status,
			boolean created,
			String txHash,
			String errorCode,
			Long blockNumber,
			int confirmationCount,
			OffsetDateTime completedAt
	) {
	}

	public record MentoringEscrowSnapshot(
			String status, String requestId, Integer styleId, Integer price, String deadline
	) {
	}

	private record MentoringDeclineSnapshot(String status) {
	}

	private record ReprocessRequest(String operator) {
	}

	/**
	 * @param outcome       REOPENED·INVESTIGATE·NOT_FAILED·NOT_FOUND
	 * @param requestStatus 다시 열기 전의 Blockchain 요청 상태
	 * @param chainStatus   체인의 에스크로 상태(NONE·REQUESTED·RELEASED·DECLINED·REFUNDED). 읽지 않았으면 null
	 */
	public record ReprocessSnapshot(String requestId, String outcome, String requestStatus, String chainStatus) {
	}
}
