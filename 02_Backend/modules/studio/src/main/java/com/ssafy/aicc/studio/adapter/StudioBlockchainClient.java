package com.ssafy.aicc.studio.adapter;

import java.math.BigInteger;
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
 * Studio 가 쓰는 Blockchain Service 내부 API 두 개 — 토큰 잔액과 생성 소각 영수증(MSA 5단계, 상위 설계 §9 단계 5
 * "Wallet/잔액 조회를 Blockchain 내부 API 로"). app 의 {@code BlockchainRemoteClient} 중 이 두 호출만 Studio 가 가진다 —
 * studio-service 는 app 코드를 싣지 않는다(Evaluation 의 {@code RewardRequestClient} 와 같은 방식, 결정 #24). 설정 키와
 * 오류 변환은 그 클라이언트와 같다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
public class StudioBlockchainClient {

	private static final ParameterizedTypeReference<ApiResponse<TokenBalanceSnapshot>> TOKEN_BALANCE_TYPE =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<StudioBurnSnapshot>> STUDIO_BURN_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;

	StudioBlockchainClient(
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

	/**
	 * @return 온체인 잔액(정수 토큰)
	 * @throws RuntimeException 원격을 부를 수 없거나 응답이 이상하면. 부른 쪽이 503 으로 바꾼다
	 */
	public long tokenBalance(String walletAddress) {
		ApiResponse<TokenBalanceSnapshot> response = client.get()
				.uri("/internal/v1/wallets/{walletAddress}/token-balance", walletAddress)
				.header("X-Trace-Id", TraceIdContext.currentOrCreate())
				.retrieve()
				.body(TOKEN_BALANCE_TYPE);
		if (response == null || response.data() == null) {
			throw new IllegalStateException("Blockchain Service returned no token balance");
		}
		return response.data().wholeTokens();
	}

	/**
	 * @return 확정됐으면 true, 아직 블록에 없으면 false
	 * @throws BusinessException 영수증이 틀렸으면 400 {@code VALIDATION_FAILED}, 확인할 수 없으면 503
	 */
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
				throw paymentUnavailable();
			}
			String status = response.data().status();
			return switch (status == null ? "" : status) {
				case "CONFIRMED" -> true;
				case "PENDING" -> false;
				default -> throw paymentUnavailable();
			};
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 400) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
						"결제 영수증을 확인하지 못했습니다.");
			}
			throw paymentUnavailable();
		} catch (RestClientException exception) {
			throw paymentUnavailable();
		}
	}

	private static BusinessException paymentUnavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 결제를 확인할 수 없습니다.");
	}

	record TokenBalanceSnapshot(
			String walletAddress, String amountRaw, int decimals, String symbol, String blockNumber
	) {
		long wholeTokens() {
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

	private record StudioBurnSnapshot(String status) {
	}
}
