package com.ssafy.aicc.identity.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/** 전환기에는 app이 제공한다. 제재 데이터 이관 시 확정된 소유 서비스로 함께 옮긴다. */
@RestController
@ConditionalOnProperty(prefix = "aicc.sanction.internal", name = "enabled", havingValue = "true")
class RewardEligibilityInternalController {
	private final JdbcClient jdbc;
	private final byte[] expectedKey;

	RewardEligibilityInternalController(
			JdbcClient jdbc, @Value("${AICC_SERVICE_INTERNAL_KEY:}") String key
	) {
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for sanction lookup");
		}
		this.jdbc = jdbc;
		this.expectedKey = key.getBytes(StandardCharsets.UTF_8);
	}

	@GetMapping("/internal/v1/users/{userId}/reward-eligibility")
	ApiResponse<EligibilityResponse> check(
			@PathVariable long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		if (key == null || !MessageDigest.isEqual(
				expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
		if (userId <= 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "userId must be positive");
		}
		boolean blocked = jdbc.sql("""
				SELECT EXISTS (
				    SELECT 1 FROM user_sanctions
				    WHERE user_id = :userId
				      AND status IN ('REWARD_BLOCKED', 'SUSPENDED')
				)
				""").param("userId", userId).query(Boolean.class).single();
		return ApiResponse.of(new EligibilityResponse(blocked));
	}

	record EligibilityResponse(boolean rewardBlocked) {
	}
}
