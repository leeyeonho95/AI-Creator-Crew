package com.ssafy.aicc.evaluation.internal;

import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.InternalApiKeys;
import com.ssafy.aicc.common.composition.MentorFragments;
import com.ssafy.aicc.common.composition.MentorFragments.Candidates;
import com.ssafy.aicc.common.composition.MentorFragments.Details;
import com.ssafy.aicc.common.composition.MentorFragments.DetailsRequest;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.mentor.MentorDirectoryQuery;

/**
 * 멘토 찾기·멘토 프로필의 Evaluation 조각(6단계 정책 2). mentoring-service 가 부른다. 읽기 전용이다.
 *
 * <p>키는 여기서 본다(결정 #37 과 같다). Gateway 는 {@code /internal/**} 을 막으므로 사설망에서만 온다.
 */
@RestController
@ConditionalOnProperty(prefix = "aicc.composition.internal", name = "enabled", havingValue = "true")
class EvaluationMentorDirectoryController {

	private final MentorDirectoryQuery query;
	private final byte[] expectedKey;

	EvaluationMentorDirectoryController(MentorDirectoryQuery query, @Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		this.query = query;
		this.expectedKey = InternalApiKeys.required(key, "evaluation mentor directory");
	}

	/** 성적으로 멘토 자격이 있는 창작자 번호. {@code styleTagId} 를 주면 그 화풍에 자격이 있는 사람만 */
	@GetMapping("/internal/v1/evaluation/mentor-candidates")
	ApiResponse<Candidates> candidates(
			@RequestParam(name = "styleTagId", required = false) Long styleTagId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		if (styleTagId != null && styleTagId <= 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(new Candidates(query.qualifiedCreators(styleTagId)));
	}

	/** 창작자마다 성적·대표작·「내가 뽑은 횟수」. 물은 순서대로 한 번씩 */
	@PostMapping("/internal/v1/evaluation/mentor-details:batch-get")
	ApiResponse<Details> details(
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody(required = false) DetailsRequest request
	) {
		InternalApiKeys.check(expectedKey, key);
		if (request == null || request.creatorIds() == null || request.creatorIds().contains(null)
				|| request.viewerId() == null || request.viewerId() <= 0
				|| (request.styleTagId() != null && request.styleTagId() <= 0)
				|| request.perCreator() < 0 || request.perCreator() > MentorFragments.MAX_WORKS) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid mentor details request");
		}
		Set<Long> ids = new LinkedHashSet<>(request.creatorIds());
		if (ids.size() > MentorFragments.MAX_BATCH || ids.stream().anyMatch(id -> id <= 0)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid creatorIds");
		}
		return ApiResponse.of(new Details(query.details(ids, request.viewerId(), request.styleTagId(),
				request.perCreator(), request.badges())));
	}
}
