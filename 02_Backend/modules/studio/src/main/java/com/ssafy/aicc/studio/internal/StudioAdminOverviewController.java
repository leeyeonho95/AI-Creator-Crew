package com.ssafy.aicc.studio.internal;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.AdminFragments.StudioOverview;
import com.ssafy.aicc.common.composition.InternalApiKeys;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/** 관리자 대시보드의 Studio 조각 — 기준 시각 뒤의 생성 잡 수(결정 #37 §3.2). 조립은 app 이 한다 */
@RestController
@ConditionalOnProperty(prefix = "aicc.composition.internal", name = "enabled", havingValue = "true")
class StudioAdminOverviewController {

	private final StudioAdminOverviewQuery query;
	private final byte[] expectedKey;

	StudioAdminOverviewController(StudioAdminOverviewQuery query, @Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		this.query = query;
		// Studio 지갑 내역 API 와 같은 규칙이다 — 키가 비면 모든 요청을 거절하되 기동은 막지 않는다
		this.expectedKey = key == null || key.isBlank() ? null : key.getBytes(StandardCharsets.UTF_8);
	}

	@GetMapping("/internal/v1/admin/studio-overview")
	ApiResponse<StudioOverview> overview(
			@RequestParam(name = "since") String since,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		if (expectedKey == null) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
		InternalApiKeys.check(expectedKey, key);
		try {
			return ApiResponse.of(new StudioOverview(query.generatesSince(Instant.parse(since))));
		} catch (DateTimeParseException invalid) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
	}
}
