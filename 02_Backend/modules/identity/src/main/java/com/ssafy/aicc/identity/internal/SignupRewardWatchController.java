package com.ssafy.aicc.identity.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.outbox.SignupRewardWatch;

/**
 * 가입 보상 전달 감시(6단계 정책 10). 인프라 감시 Job({@code 06_Infra/scripts/signup-reward-check.sh})이 키로 읽고, 지연이 생기거나
 * 풀릴 때 운영 채널에 알린다. 읽기 전용이다.
 *
 * <p>키는 메서드 안에서 본다(Identity 내부 API 와 같다). identity-service 만 연다({@code aicc.identity.internal-api.enabled}).
 */
@RestController
@ConditionalOnProperty(prefix = "aicc.identity.internal-api", name = "enabled", havingValue = "true")
class SignupRewardWatchController {

	private final SignupRewardWatch watch;
	private final byte[] expectedKey;

	SignupRewardWatchController(SignupRewardWatch watch, @Value("${aicc.identity.internal-api.key:}") String key) {
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for the identity internal API");
		}
		this.watch = watch;
		this.expectedKey = key.getBytes(StandardCharsets.UTF_8);
	}

	@GetMapping("/internal/v1/ops/signup-rewards/overdue")
	ApiResponse<SignupRewardWatch.Snapshot> overdue(
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		if (key == null || !MessageDigest.isEqual(expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
		return ApiResponse.of(watch.snapshot());
	}
}
