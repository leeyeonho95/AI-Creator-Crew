package com.ssafy.aicc.studio.internal;

import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * 토큰 내역의 Studio 몫 — 이미지 생성 차감(결정 #37 의 조각 계약). 조립은 app 이 한다.
 *
 * <p>키는 메서드 안에서 본다. 키가 비면 모든 요청을 거절하되 기동은 막지 않는다.
 */
@RestController
@ConditionalOnProperty(prefix = "aicc.studio.wallet-entries.internal", name = "enabled", havingValue = "true")
class StudioWalletEntriesController {

	private static final Logger log = LoggerFactory.getLogger(StudioWalletEntriesController.class);

	private final StudioWalletEntriesQuery query;
	private final byte[] expectedKey;

	StudioWalletEntriesController(StudioWalletEntriesQuery query, @Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		this.query = query;
		this.expectedKey = key == null || key.isBlank() ? null : key.getBytes(StandardCharsets.UTF_8);
		if (expectedKey == null) {
			log.warn("AICC_SERVICE_INTERNAL_KEY 가 없어 Studio 지갑 내역 내부 API 가 모든 요청을 거절한다");
		}
	}

	@GetMapping("/internal/v1/users/{userId}/studio-wallet-entries")
	ApiResponse<WalletEntrySlice> entries(
			@PathVariable("userId") long userId,
			@RequestParam(name = "reason", required = false) String reason,
			@RequestParam(name = "limit", defaultValue = "50") int limit,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		if (expectedKey == null) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
		InternalApiKeys.check(expectedKey, key);
		if (userId <= 0 || !WalletEntrySlice.validLimit(limit)
				|| (reason != null && !StudioWalletEntriesQuery.REASON.equals(reason))) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(query.find(userId, limit));
	}
}
