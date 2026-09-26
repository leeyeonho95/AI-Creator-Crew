package com.ssafy.aicc.artwork.internal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.report.ArtworkReportQuery;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.InternalApiKeys;
import com.ssafy.aicc.common.composition.ReportFragments;
import com.ssafy.aicc.common.composition.ReportFragments.ReportWorkIds;
import com.ssafy.aicc.common.composition.ReportFragments.ReportWorks;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/** 작품 성적 리포트의 Artwork 조각(결정 #37 §6). 읽기 전용이고 조립은 app 이 한다 */
@RestController
@ConditionalOnProperty(prefix = "aicc.composition.internal", name = "enabled", havingValue = "true")
class ArtworkReportInternalController {

	private final ArtworkReportQuery query;
	private final byte[] expectedKey;

	ArtworkReportInternalController(ArtworkReportQuery query, @Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		this.query = query;
		this.expectedKey = InternalApiKeys.required(key, "artwork report");
	}

	@PostMapping("/internal/v1/artworks/report-works:batch-get")
	ApiResponse<ReportWorks> works(
			@RequestBody(required = false) ReportWorkIds request,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		if (request == null || request.artworkIds() == null || request.artworkIds().size() > ReportFragments.MAX_WORKS
				|| request.artworkIds().stream().anyMatch(id -> id == null || id <= 0)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(new ReportWorks(query.find(request.artworkIds())));
	}
}
