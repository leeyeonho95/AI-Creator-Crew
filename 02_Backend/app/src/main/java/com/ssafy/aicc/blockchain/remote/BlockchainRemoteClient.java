package com.ssafy.aicc.blockchain.remote;

import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestClientException;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;

public class BlockchainRemoteClient {
	private static final ParameterizedTypeReference<ApiResponse<RequestSnapshot>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<Map<String, String>>> REWARD_HASH_TYPE =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<WorkRegistrationSnapshot>> WORK_STATUS_TYPE =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<TokenBalanceSnapshot>> TOKEN_BALANCE_TYPE =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<PromptAccessSnapshot>> PROMPT_ACCESS_TYPE =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<StudioBurnSnapshot>> STUDIO_BURN_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;

	BlockchainRemoteClient(RestClient client) {
		this.client = client;
	}

	public RequestSnapshot session(long claimId, long userId, String walletAddress, int completedPairs) {
		return post("/internal/v1/rewards/sessions",
				new SessionRequest(claimId, userId, walletAddress, completedPairs));
	}

	public RequestSnapshot game(long claimId, long userId, String walletAddress, int amountTokens) {
		return post("/internal/v1/rewards/games",
				new GameRequest(claimId, userId, walletAddress, amountTokens));
	}

	public Optional<RequestSnapshot> request(String requestId) {
		try {
			ApiResponse<RequestSnapshot> response = client.get()
					.uri("/internal/v1/requests/{requestId}", requestId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve().body(RESPONSE_TYPE);
			return Optional.of(requireRequest(response));
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 404) return Optional.empty();
			throw unavailable();
		} catch (RestClientException exception) {
			throw unavailable();
		}
	}

	public Map<String, String> confirmedRewardHashes(List<String> requestIds) {
		if (requestIds.isEmpty()) return Map.of();
		try {
			ApiResponse<Map<String, String>> response = client.post()
					.uri("/internal/v1/requests/confirmed-tx-hashes:batch-get")
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.body(new RewardHashLookup(requestIds))
					.retrieve().body(REWARD_HASH_TYPE);
			if (response == null || response.data() == null) {
				throw unavailable();
			}
			return response.data();
		} catch (RestClientException exception) {
			throw unavailable();
		}
	}

	public Optional<WorkRegistrationSnapshot> workRegistration(long artworkId) {
		if (artworkId <= 0) throw new IllegalArgumentException("artworkId must be positive");
		try {
			ApiResponse<WorkRegistrationSnapshot> response = client.get()
					.uri("/internal/v1/work-registrations/{artworkId}", artworkId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve()
					.body(WORK_STATUS_TYPE);
			if (response == null || response.data() == null
					|| response.data().requestId() == null || response.data().requestId().isBlank()
					|| response.data().status() == null || response.data().status().isBlank()) {
				throw unavailable();
			}
			return Optional.of(response.data());
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 404) return Optional.empty();
			throw unavailable();
		} catch (RestClientException exception) {
			throw unavailable();
		}
	}

	public TokenBalanceSnapshot tokenBalance(String walletAddress) {
		try {
			ApiResponse<TokenBalanceSnapshot> response = client.get()
					.uri("/internal/v1/wallets/{walletAddress}/token-balance", walletAddress)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve()
					.body(TOKEN_BALANCE_TYPE);
			if (response == null || response.data() == null) {
				throw unavailable();
			}
			return response.data();
		} catch (RestClientResponseException exception) {
			throw unavailable();
		} catch (RestClientException exception) {
			throw unavailable();
		}
	}

	public boolean promptHasAccess(long artworkId, String buyerAddress) {
		try {
			ApiResponse<PromptAccessSnapshot> response = client.get()
					.uri(builder -> builder.path("/internal/v1/prompt-unlocks/{artworkId}/access")
							.queryParam("buyerAddress", buyerAddress)
							.build(artworkId))
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve()
					.body(PROMPT_ACCESS_TYPE);
			if (response == null || response.data() == null) {
				throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
						"지금은 구매를 확인할 수 없습니다.");
			}
			return response.data().hasAccess();
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 400) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
						"구매를 확인하지 못했습니다.");
			}
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 구매를 확인할 수 없습니다.");
		} catch (RestClientException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 구매를 확인할 수 없습니다.");
		}
	}

	public boolean verifyStudioBurn(String txHash, String walletAddress, int amountTokens) {
		try {
			ApiResponse<StudioBurnSnapshot> response = client.get()
					.uri(builder -> builder.path("/internal/v1/receipts/{txHash}/studio-burn")
							.queryParam("walletAddress", walletAddress)
							.queryParam("amountTokens", amountTokens)
							.build(txHash))
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve()
					.body(STUDIO_BURN_TYPE);
			if (response == null || response.data() == null) {
				throw unavailable();
			}
			String status = response.data().status();
			return switch (status == null ? "" : status) {
				case "CONFIRMED" -> true;
				case "PENDING" -> false;
				default -> throw unavailable();
			};
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 400) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
						"결제 영수증을 확인하지 못했습니다.");
			}
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 결제를 확인할 수 없습니다.");
		} catch (RestClientException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 결제를 확인할 수 없습니다.");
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
				throw new BusinessException(CommonErrorCode.CONFLICT,
						"같은 업무 식별자에 다른 요청 값이 전달되었습니다.");
			}
			if (exception.getStatusCode().value() == 400) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			throw unavailable();
		} catch (RestClientException exception) {
			// A timeout can happen after the remote service persisted the deterministic request.
			// The caller must not generate a different id or payload when it retries.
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
					"UNKNOWN", "REJECTED", "VOIDED" -> { return response.data(); }
			default -> throw unavailable();
		}
	}

	private static BusinessException unavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
	}

	private record SessionRequest(long claimId, long userId, String walletAddress, int completedPairs) {
	}

	private record GameRequest(long claimId, long userId, String walletAddress, int amountTokens) {
	}

	private record RewardHashLookup(List<String> requestIds) {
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

	public record WorkRegistrationSnapshot(
			String requestId,
			String status,
			String contentHash,
			String metadataHash,
			String metadataUri,
			String txHash,
			String contractAddress,
			Long blockNumber,
			int confirmationCount
	) {
	}

	public record TokenBalanceSnapshot(
			String walletAddress, String amountRaw, int decimals, String symbol, String blockNumber
	) {
		public long wholeTokens() {
			if (amountRaw == null || decimals != 18 || !"CREW".equals(symbol)) {
				throw new IllegalStateException("Blockchain Service returned an invalid token balance");
			}
			BigInteger raw = new BigInteger(amountRaw);
			if (raw.signum() < 0) {
				throw new IllegalStateException("Blockchain Service returned a negative token balance");
			}
			return raw.divide(BigInteger.TEN.pow(decimals)).longValueExact();
		}
	}

	private record PromptAccessSnapshot(boolean hasAccess) {
	}

	private record StudioBurnSnapshot(String status) {
	}
}
