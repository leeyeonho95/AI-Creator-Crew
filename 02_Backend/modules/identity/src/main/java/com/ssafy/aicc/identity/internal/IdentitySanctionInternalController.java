package com.ssafy.aicc.identity.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.application.SanctionService;
import com.ssafy.aicc.identity.domain.UserSanctionStatus;

/**
 * 제재 명령과 보상 자격 판정(결정 #35). 관리자 화면을 조립하는 쪽(전환기에는 app)이 제재를 정하고, Evaluation 이 보상을 보내기
 * 전에 자격을 묻는다. 키는 메서드 안에서 본다 — {@link IdentityInternalController} 와 같은 규칙이다.
 */
@RestController
@RequestMapping("/internal/v1/users")
@ConditionalOnProperty(prefix = "aicc.identity.internal-api", name = "enabled", havingValue = "true")
class IdentitySanctionInternalController {

	private final SanctionService sanctions;
	private final byte[] expectedKey;

	IdentitySanctionInternalController(
			SanctionService sanctions, @Value("${aicc.identity.internal-api.key:}") String key) {
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for the identity internal API");
		}
		this.sanctions = sanctions;
		this.expectedKey = key.getBytes(StandardCharsets.UTF_8);
	}

	/** 같은 단계를 다시 보내도 결과가 같다. 없는 사용자는 404 {@code USER_NOT_FOUND} */
	@PostMapping("/{userId}/sanctions")
	ApiResponse<SanctionResponse> sanction(
			@PathVariable("userId") long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody(required = false) SanctionRequest request
	) {
		requireKey(key);
		requireUser(userId);
		UserSanctionStatus status = request == null ? null : parse(request.status());
		if (status == null || request.decidedBy() == null || request.decidedBy() <= 0
				|| (request.note() != null && request.note().length() > 500)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
					"status must be NORMAL, REVIEW, REWARD_BLOCKED or SUSPENDED with decidedBy");
		}
		sanctions.apply(userId, status, request.note(), request.decidedBy());
		return ApiResponse.of(new SanctionResponse(status.name(), sanctions.rewardBlocked(userId)));
	}

	/** Evaluation 이 투표·게임 보상을 보내기 전에 묻는다. 제재 기록이 없으면 막지 않는다 */
	@GetMapping("/{userId}/reward-eligibility")
	ApiResponse<EligibilityResponse> eligibility(
			@PathVariable("userId") long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		requireKey(key);
		requireUser(userId);
		return ApiResponse.of(new EligibilityResponse(sanctions.rewardBlocked(userId)));
	}

	private static void requireUser(long userId) {
		if (userId <= 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "userId must be positive");
		}
	}

	private static UserSanctionStatus parse(String status) {
		if (status == null) {
			return null;
		}
		try {
			return UserSanctionStatus.valueOf(status);
		} catch (IllegalArgumentException invalid) {
			return null;
		}
	}

	private void requireKey(String key) {
		if (key == null || !MessageDigest.isEqual(expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
	}

	record SanctionRequest(String status, String note, Long decidedBy) {
	}

	record SanctionResponse(String status, boolean rewardBlocked) {
	}

	/** 응답 모양은 옛 app 의 제재 판정 내부 API 와 같다 */
	record EligibilityResponse(boolean rewardBlocked) {
	}
}
