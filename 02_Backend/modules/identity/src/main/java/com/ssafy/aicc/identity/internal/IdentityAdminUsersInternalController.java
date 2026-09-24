package com.ssafy.aicc.identity.internal;

import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.AdminFragments;
import com.ssafy.aicc.common.composition.AdminFragments.AdminUser;
import com.ssafy.aicc.common.composition.AdminFragments.AdminUserPage;
import com.ssafy.aicc.common.composition.InternalApiKeys;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.admin.AdminUserDirectoryQuery;
import com.ssafy.aicc.identity.error.IdentityErrorCode;

/**
 * 관리자 회원 목록의 바탕 조각(결정 #37 §3.1). 조립은 app 이 한다. 키는 메서드 안에서 본다 — 다른 Identity 내부 API 와 같은 규칙이다.
 */
@RestController
@RequestMapping("/internal/v1/admin/users")
@ConditionalOnProperty(prefix = "aicc.identity.internal-api", name = "enabled", havingValue = "true")
class IdentityAdminUsersInternalController {

	private static final Set<String> STATUSES = Set.of("NORMAL", "REVIEW", "REWARD_BLOCKED", "SUSPENDED");

	private final AdminUserDirectoryQuery query;
	private final byte[] expectedKey;

	IdentityAdminUsersInternalController(AdminUserDirectoryQuery query,
			@Value("${aicc.identity.internal-api.key:}") String key) {
		this.query = query;
		this.expectedKey = InternalApiKeys.required(key, "the identity internal API");
	}

	/** {@code sanctioned=true} 면 제재가 걸린 사람을 최근 판정 순으로, 아니면 검색어·상태로 거른 목록을 가입 역순으로 준다 */
	@GetMapping
	ApiResponse<AdminUserPage> users(
			@RequestParam(name = "keyword", required = false) String keyword,
			@RequestParam(name = "status", required = false) String status,
			@RequestParam(name = "sanctioned", defaultValue = "false") boolean sanctioned,
			@RequestParam(name = "limit", defaultValue = "50") int limit,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		if (limit < 1 || limit > AdminFragments.MAX_IDS || (status != null && !STATUSES.contains(status))
				|| (keyword != null && keyword.length() > 100)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(sanctioned ? query.sanctioned(limit) : query.find(keyword, status, limit));
	}

	/** 없는 사용자는 404 {@code USER_NOT_FOUND} — 경로가 없어 난 404 와 구별한다 */
	@GetMapping("/{userId}")
	ApiResponse<AdminUser> user(
			@PathVariable("userId") long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		return ApiResponse.of(query.findOne(userId)
				.orElseThrow(() -> new BusinessException(IdentityErrorCode.USER_NOT_FOUND)));
	}
}
