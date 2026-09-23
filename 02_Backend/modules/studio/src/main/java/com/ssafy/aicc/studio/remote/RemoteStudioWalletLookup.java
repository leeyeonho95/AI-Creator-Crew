package com.ssafy.aicc.studio.remote;

import java.util.Optional;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;
import com.ssafy.aicc.studio.application.StudioWalletLookup;

/**
 * 지갑을 Identity 내부 API({@code GET /internal/v1/users/{userId}})로 읽는다(MSA 5단계). 판정은 같은 app 의
 * {@code CurrentUserQueryService.findActiveUser} 와 같다 — 없는 사용자는 401, 활성이 아니면 403.
 */
class RemoteStudioWalletLookup implements StudioWalletLookup {

	private static final ParameterizedTypeReference<ApiResponse<InternalUser>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;

	RemoteStudioWalletLookup(RestClient client) {
		this.client = client;
	}

	@Override
	public Optional<String> activeWallet(long userId) {
		InternalUser user = load(userId);
		if (!"ACTIVE".equals(user.status())) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN);
		}
		String wallet = user.walletAddress();
		return wallet == null || wallet.isBlank() ? Optional.empty() : Optional.of(wallet);
	}

	private InternalUser load(long userId) {
		try {
			ApiResponse<InternalUser> response = client.get()
					.uri("/internal/v1/users/{userId}", userId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve()
					.body(RESPONSE_TYPE);
			if (response == null || response.data() == null) {
				throw unavailable();
			}
			return response.data();
		} catch (RestClientResponseException exception) {
			// 없는 사용자는 Identity 가 전용 코드로 답한다. 경로 없음 404(설정 어긋남)는 503 이다
			if (exception.getStatusCode().value() == 404
					&& exception.getResponseBodyAsString().replace(" ", "").contains("\"code\":\"USER_NOT_FOUND\"")) {
				// 토큰은 유효한데 사용자가 없다(탈퇴 뒤 삭제). 같은 app 에서처럼 인증 실패로 본다
				throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
			}
			throw unavailable();
		} catch (RestClientException exception) {
			throw unavailable();
		}
	}

	private static BusinessException unavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 지갑을 확인할 수 없습니다.");
	}

	private record InternalUser(String userId, String status, String walletAddress) {
	}
}
