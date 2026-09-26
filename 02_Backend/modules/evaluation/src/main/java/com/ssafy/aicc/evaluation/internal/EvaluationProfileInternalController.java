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
import com.ssafy.aicc.common.composition.ProfileFragments;
import com.ssafy.aicc.common.composition.ProfileFragments.EvaluationProfile;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.profile.EvaluationProfileQuery;

/** 프로필의 Evaluation 조각(결정 #37 §5). 읽기 전용이고 조립은 app 이 한다 */
@RestController
@ConditionalOnProperty(prefix = "aicc.composition.internal", name = "enabled", havingValue = "true")
class EvaluationProfileInternalController {

	private final EvaluationProfileQuery query;
	private final byte[] expectedKey;

	EvaluationProfileInternalController(EvaluationProfileQuery query, @Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		this.query = query;
		this.expectedKey = InternalApiKeys.required(key, "evaluation profile");
	}

	@GetMapping("/internal/v1/users/{userId}/evaluation-profile")
	ApiResponse<EvaluationProfile> profile(
			@PathVariable("userId") long userId,
			@RequestParam(name = "best", defaultValue = "0") int best,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		if (userId <= 0 || best < 0 || best > ProfileFragments.MAX_WORKS) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(query.find(userId, best));
	}

	/** 멘토 자격만(내 설정 화면). 자기 작품만 보는 가벼운 판정이다 */
	@GetMapping("/internal/v1/users/{userId}/mentor-qualification")
	ApiResponse<MentorQualification> mentorQualification(
			@PathVariable("userId") long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		if (userId <= 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(new MentorQualification(query.qualifiedByRecord(userId)));
	}

	record MentorQualification(boolean qualifiedByRecord) {
	}
}
