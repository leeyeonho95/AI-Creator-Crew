package com.ssafy.aicc.artwork.internal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.purchase.ArtworkWalletEntriesQuery;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.InternalApiKeys;
import com.ssafy.aicc.common.composition.WalletEntrySlice;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/** 토큰 내역의 Artwork 몫 — 프롬프트 열람권 구매·판매(결정 #37 의 조각 계약). 조립은 app 이 한다 */
@RestController
@ConditionalOnProperty(prefix = "aicc.composition.internal", name = "enabled", havingValue = "true")
class ArtworkWalletEntriesController {

	private final ArtworkWalletEntriesQuery query;
	private final byte[] expectedKey;

	ArtworkWalletEntriesController(ArtworkWalletEntriesQuery query, @Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		this.query = query;
		this.expectedKey = InternalApiKeys.required(key, "artwork wallet entries");
	}

	@GetMapping("/internal/v1/users/{userId}/artwork-wallet-entries")
	ApiResponse<WalletEntrySlice> entries(
			@PathVariable("userId") long userId,
			@RequestParam(name = "reason", required = false) String reason,
			@RequestParam(name = "limit", defaultValue = "50") int limit,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		if (userId <= 0 || !WalletEntrySlice.validLimit(limit)
				|| (reason != null && !ArtworkWalletEntriesQuery.REASONS.contains(reason))) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(query.find(userId, reason, limit));
	}
}
