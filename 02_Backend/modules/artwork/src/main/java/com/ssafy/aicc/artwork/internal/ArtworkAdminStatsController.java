package com.ssafy.aicc.artwork.internal;

import java.time.Instant;
import java.time.format.DateTimeParseException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.admin.ArtworkAdminStatsQuery;
import com.ssafy.aicc.artwork.service.StyleActivationService;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.AdminFragments;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkOverview;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkStyleStats;
import com.ssafy.aicc.common.composition.AdminFragments.CreatorWorksList;
import com.ssafy.aicc.common.composition.AdminFragments.UserIds;
import com.ssafy.aicc.common.composition.InternalApiKeys;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/** 관리자 조회의 Artwork 조각(결정 #37 §3)과 화풍 켜고 끄기. 조립은 app 이 한다 */
@RestController
@RequestMapping("/internal/v1/admin")
@ConditionalOnProperty(prefix = "aicc.composition.internal", name = "enabled", havingValue = "true")
class ArtworkAdminStatsController {

	private final ArtworkAdminStatsQuery query;
	private final StyleActivationService styles;
	private final byte[] expectedKey;

	ArtworkAdminStatsController(ArtworkAdminStatsQuery query, StyleActivationService styles,
			@Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		this.query = query;
		this.styles = styles;
		this.expectedKey = InternalApiKeys.required(key, "artwork admin stats");
	}

	@PostMapping("/creator-stats")
	ApiResponse<CreatorWorksList> creatorStats(
			@RequestBody(required = false) UserIds request,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		if (request == null || request.userIds() == null || request.userIds().size() > AdminFragments.MAX_IDS) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(new CreatorWorksList(query.works(request.userIds())));
	}

	@GetMapping("/artwork-overview")
	ApiResponse<ArtworkOverview> overview(
			@RequestParam(name = "since") String since,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		return ApiResponse.of(query.overview(instant(since)));
	}

	@GetMapping("/artwork-style-stats")
	ApiResponse<ArtworkStyleStats> styleStats(
			@RequestParam(name = "styleId", required = false) Long styleId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		return ApiResponse.of(new ArtworkStyleStats(styleId == null ? query.styles() : query.style(styleId)));
	}

	/**
	 * 화풍을 켜고 끈다 — Artwork 소유 쓰기. 관리자 화면을 조립하는 app 이 부른다. "이 값으로 정한다"라 다시 보내도 결과가 같다.
	 * 화풍이 아니면 404 {@code RESOURCE_NOT_FOUND}.
	 */
	@PostMapping("/styles/{styleId}/active")
	ApiResponse<StyleActive> setActive(
			@PathVariable("styleId") long styleId,
			@RequestBody(required = false) StyleActive request,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		if (request == null || request.active() == null) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		styles.setActive(styleId, request.active());
		return ApiResponse.of(request);
	}

	record StyleActive(Boolean active) {
	}

	static Instant instant(String value) {
		try {
			return Instant.parse(value);
		} catch (DateTimeParseException invalid) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
	}
}
