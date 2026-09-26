package com.ssafy.aicc.evaluation.internal;

import java.time.Instant;
import java.time.format.DateTimeParseException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.AdminFragments;
import com.ssafy.aicc.common.composition.AdminFragments.EvaluationOverview;
import com.ssafy.aicc.common.composition.AdminFragments.EvaluationStyleStats;
import com.ssafy.aicc.common.composition.AdminFragments.UserIds;
import com.ssafy.aicc.common.composition.AdminFragments.VoterStatsList;
import com.ssafy.aicc.common.composition.InternalApiKeys;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.admin.EvaluationAdminStatsQuery;

/** 관리자 조회의 Evaluation 조각(결정 #37 §3). 읽기 전용이고 조립은 app 이 한다 */
@RestController
@RequestMapping("/internal/v1/admin")
@ConditionalOnProperty(prefix = "aicc.composition.internal", name = "enabled", havingValue = "true")
class EvaluationAdminStatsController {

	private final EvaluationAdminStatsQuery query;
	private final byte[] expectedKey;

	EvaluationAdminStatsController(EvaluationAdminStatsQuery query,
			@Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		this.query = query;
		this.expectedKey = InternalApiKeys.required(key, "evaluation admin stats");
	}

	@PostMapping("/voter-stats")
	ApiResponse<VoterStatsList> voterStats(
			@RequestBody(required = false) UserIds request,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		if (request == null || request.userIds() == null || request.userIds().size() > AdminFragments.MAX_IDS) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(new VoterStatsList(query.voters(request.userIds())));
	}

	@GetMapping("/evaluation-overview")
	ApiResponse<EvaluationOverview> overview(
			@RequestParam(name = "since") String since,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		try {
			return ApiResponse.of(new EvaluationOverview(query.sessionsSince(Instant.parse(since))));
		} catch (DateTimeParseException invalid) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
	}

	@GetMapping("/evaluation-style-stats")
	ApiResponse<EvaluationStyleStats> styleStats(
			@RequestParam(name = "styleId", required = false) Long styleId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		return ApiResponse.of(new EvaluationStyleStats(query.styles(styleId)));
	}
}
