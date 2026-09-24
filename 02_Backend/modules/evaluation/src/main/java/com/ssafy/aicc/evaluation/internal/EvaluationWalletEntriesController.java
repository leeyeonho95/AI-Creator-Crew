package com.ssafy.aicc.evaluation.internal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.InternalApiKeys;
import com.ssafy.aicc.common.composition.WalletEntrySlice;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * Evaluation 소유의 투표·게임 보상 기록만 조회한다(결정 #37 의 조각 계약). 거래 확정 여부와 해시는 Blockchain 소유다.
 */
@RestController
@ConditionalOnProperty(prefix = "aicc.evaluation.wallet-entries.internal", name = "enabled", havingValue = "true")
class EvaluationWalletEntriesController {

	private final EvaluationWalletEntriesQuery query;
	private final byte[] expectedKey;

	EvaluationWalletEntriesController(EvaluationWalletEntriesQuery query,
			@Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		this.query = query;
		this.expectedKey = InternalApiKeys.required(key, "evaluation wallet entries");
	}

	@GetMapping("/internal/v1/users/{userId}/evaluation-wallet-entries")
	ApiResponse<WalletEntrySlice> entries(
			@PathVariable("userId") long userId,
			@RequestParam(name = "reason", required = false) String reason,
			@RequestParam(name = "limit", defaultValue = "50") int limit,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		if (userId <= 0 || !WalletEntrySlice.validLimit(limit)
				|| (reason != null && !EvaluationWalletEntriesQuery.REASONS.contains(reason))) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(query.find(userId, reason, limit));
	}
}
