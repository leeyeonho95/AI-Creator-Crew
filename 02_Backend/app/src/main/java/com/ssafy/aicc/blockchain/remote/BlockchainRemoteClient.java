package com.ssafy.aicc.blockchain.remote;

import java.time.OffsetDateTime;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;

public class BlockchainRemoteClient {
	private static final ParameterizedTypeReference<ApiResponse<RequestSnapshot>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;

	BlockchainRemoteClient(RestClient client) {
		this.client = client;
	}

	public RequestSnapshot signup(long userId, String walletAddress) {
		return post("/internal/v1/rewards/signup", new SignupRequest(userId, walletAddress));
	}

	public RequestSnapshot session(long claimId, long userId, String walletAddress, int completedPairs) {
		return post("/internal/v1/rewards/sessions",
				new SessionRequest(claimId, userId, walletAddress, completedPairs));
	}

	public RequestSnapshot game(long claimId, long userId, String walletAddress, int amountTokens) {
		return post("/internal/v1/rewards/games",
				new GameRequest(claimId, userId, walletAddress, amountTokens));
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
				throw new BusinessException(CommonErrorCode.CONFLICT,
						"같은 보상 식별자에 다른 요청 값이 전달되었습니다.");
			}
			if (exception.getStatusCode().is5xxServerError()) {
				throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
			}
			throw exception;
		}
		if (response == null || response.data() == null || response.data().status() == null) {
			throw new IllegalStateException("Blockchain Service returned an incomplete response");
		}
		return response.data();
	}

	private record SignupRequest(long userId, String walletAddress) {
	}

	private record SessionRequest(long claimId, long userId, String walletAddress, int completedPairs) {
	}

	private record GameRequest(long claimId, long userId, String walletAddress, int amountTokens) {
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
}
