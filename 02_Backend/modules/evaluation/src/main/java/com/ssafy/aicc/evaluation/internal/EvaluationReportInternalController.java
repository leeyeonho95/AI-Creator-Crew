package com.ssafy.aicc.evaluation.internal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.InternalApiKeys;
import com.ssafy.aicc.common.composition.ReportFragments.ReportRating;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.report.EvaluationReportQuery;

/** 작품 성적 리포트의 Evaluation 조각(결정 #37 §6). 읽기 전용이고 조립은 app 이 한다 */
@RestController
@ConditionalOnProperty(prefix = "aicc.composition.internal", name = "enabled", havingValue = "true")
class EvaluationReportInternalController {

	private final EvaluationReportQuery query;
	private final byte[] expectedKey;

	EvaluationReportInternalController(EvaluationReportQuery query, @Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		this.query = query;
		this.expectedKey = InternalApiKeys.required(key, "evaluation report");
	}

	@GetMapping("/internal/v1/evaluation/artworks/{artworkId}/report")
	ApiResponse<ReportRating> report(
			@PathVariable("artworkId") long artworkId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		if (artworkId <= 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(query.find(artworkId));
	}
}
