package com.ssafy.aicc.identity.internal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.InternalApiKeys;
import com.ssafy.aicc.common.composition.ProfileFragments.ProfileCard;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.identity.profile.ProfileCardQuery;
import com.ssafy.aicc.common.error.BusinessException;

/** 프로필의 Identity 조각(결정 #37 §5). 활동 중이 아니거나 없는 사람은 404 {@code USER_NOT_FOUND} */
@RestController
@ConditionalOnProperty(prefix = "aicc.identity.internal-api", name = "enabled", havingValue = "true")
class IdentityProfileCardInternalController {

	private final ProfileCardQuery query;
	private final byte[] expectedKey;

	IdentityProfileCardInternalController(ProfileCardQuery query, @Value("${aicc.identity.internal-api.key:}") String key) {
		this.query = query;
		this.expectedKey = InternalApiKeys.required(key, "the identity internal API");
	}

	@GetMapping("/internal/v1/users/{userId}/profile-card")
	ApiResponse<ProfileCard> card(
			@PathVariable("userId") long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		return ApiResponse.of(query.find(userId).orElseThrow(() -> new BusinessException(IdentityErrorCode.USER_NOT_FOUND)));
	}
}
