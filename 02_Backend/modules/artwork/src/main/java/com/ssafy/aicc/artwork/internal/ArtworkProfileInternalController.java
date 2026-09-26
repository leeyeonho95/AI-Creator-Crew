package com.ssafy.aicc.artwork.internal;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.profile.ArtworkProfileQuery;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.InternalApiKeys;
import com.ssafy.aicc.common.composition.ProfileFragments;
import com.ssafy.aicc.common.composition.ProfileFragments.ArtworkProfile;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/** 프로필의 Artwork 조각(결정 #37 §5). 읽기 전용이고 조립은 app 이 한다 */
@RestController
@ConditionalOnProperty(prefix = "aicc.composition.internal", name = "enabled", havingValue = "true")
class ArtworkProfileInternalController {

	private final ArtworkProfileQuery query;
	private final byte[] expectedKey;

	ArtworkProfileInternalController(ArtworkProfileQuery query, @Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		this.query = query;
		this.expectedKey = InternalApiKeys.required(key, "artwork profile");
	}

	@GetMapping("/internal/v1/users/{userId}/artwork-profile")
	ApiResponse<ArtworkProfile> profile(
			@PathVariable("userId") long userId,
			@RequestParam(name = "recent", defaultValue = "0") int recent,
			@RequestParam(name = "ids", required = false) List<Long> ids,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		List<Long> picked = ids == null ? List.of() : ids;
		if (userId <= 0 || recent < 0 || recent > ProfileFragments.MAX_WORKS || picked.size() > ProfileFragments.MAX_WORKS
				|| picked.stream().anyMatch(id -> id == null || id <= 0)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(query.find(userId, recent, picked));
	}
}
