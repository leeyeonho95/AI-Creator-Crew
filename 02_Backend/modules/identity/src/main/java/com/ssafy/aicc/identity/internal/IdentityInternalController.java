package com.ssafy.aicc.identity.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;
import com.ssafy.aicc.identity.application.SanctionService;
import com.ssafy.aicc.identity.application.UserStatusService;
import com.ssafy.aicc.identity.domain.UserStatus;

/**
 * Identity 내부 API({@code features/identity/msa-identity-service.md} §6.1, §6.3 B1).
 *
 * <p><b>키는 여기서 본다.</b> 필터나 원본 URI 접두사로 대상을 고르면 {@code /%69nternal/},
 * {@code /internal;a=b/} 같은 경로가 건너뛴다(Blockchain 내부 필터에서 재현). 라우팅이 끝난 뒤
 * 메서드 안에서 비교하면 경로 해석 차이가 없다. Gateway 는 {@code /internal/**} 을 막으므로 사설망에서만 온다.
 *
 * <p>{@code aicc.identity.internal-api.enabled=true} 인 실행 파일(identity-service)만 연다. 같은 모듈을 쓰는
 * {@code app} 은 끈다 — 같은 계약을 두 곳이 답하면 어느 쪽이 정본인지 흐려진다.
 */
@RestController
@RequestMapping("/internal/v1/users")
@ConditionalOnProperty(prefix = "aicc.identity.internal-api", name = "enabled", havingValue = "true")
class IdentityInternalController {

	private final CurrentUserQueryService users;
	private final UserStatusService statuses;
	private final SanctionService sanctions;
	private final Clock clock;
	private final byte[] expectedKey;

	IdentityInternalController(
			CurrentUserQueryService users,
			UserStatusService statuses,
			SanctionService sanctions,
			Clock clock,
			@Value("${aicc.identity.internal-api.key:}") String key
	) {
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for the identity internal API");
		}
		this.users = users;
		this.statuses = statuses;
		this.sanctions = sanctions;
		this.clock = clock;
		this.expectedKey = key.getBytes(StandardCharsets.UTF_8);
	}

	/** 지갑·상태 조회. 다른 서비스가 {@code CurrentUserQueryService} Java 호출 대신 쓴다 */
	@GetMapping("/{userId}")
	ApiResponse<InternalUserResponse> find(
			@PathVariable("userId") long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		requireKey(key);
		return ApiResponse.of(InternalUserResponse.from(load(userId)));
	}

	/**
	 * 계정 정지·복구. 호출자는 Admin(전환기 {@code app}) 이다.
	 *
	 * <p>같은 상태 재요청은 그대로 성공한다(멱등). 정지는 ACTIVE 만, 복구는 SUSPENDED 만 한다 —
	 * 탈퇴 계정을 되살리는 요청처럼 규칙상 갈 수 없는 전이는 409 다. 세션은 다음 갱신에서 끊긴다(§5.5).
	 */
	@PostMapping("/{userId}/status")
	ApiResponse<InternalUserResponse> changeStatus(
			@PathVariable("userId") long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody(required = false) StatusChangeRequest request
	) {
		requireKey(key);
		UserStatus target = request == null ? null : parse(request.status());
		if (target == null) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "status must be ACTIVE or SUSPENDED");
		}
		load(userId);
		if (target == UserStatus.SUSPENDED) {
			statuses.suspend(userId, clock.instant());
		} else if (statuses.restoreActive(userId, clock.instant())) {
			// 이 명령이 계정을 되살렸으니 제재가 쥔 정지는 끝났다(결정 #35, V52)
			sanctions.releaseSuspensionHold(userId);
		}
		CurrentUserResult after = load(userId);
		if (after.status() != target) {
			throw new BusinessException(CommonErrorCode.CONFLICT,
					"cannot change " + after.status() + " to " + target);
		}
		return ApiResponse.of(InternalUserResponse.from(after));
	}

	private CurrentUserResult load(long userId) {
		if (userId <= 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "userId must be positive");
		}
		return users.findUser(userId)
				// 경로 없음 404(RESOURCE_NOT_FOUND)와 구분되게 전용 코드로 답한다 — 부른 쪽이 "없는 사용자"로 확정해도 되는 경우다
				.orElseThrow(() -> new BusinessException(com.ssafy.aicc.identity.error.IdentityErrorCode.USER_NOT_FOUND));
	}

	private void requireKey(String key) {
		if (key == null || !MessageDigest.isEqual(expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
	}

	private static UserStatus parse(String status) {
		if ("ACTIVE".equals(status)) return UserStatus.ACTIVE;
		if ("SUSPENDED".equals(status)) return UserStatus.SUSPENDED;
		return null;
	}

	/** @param reason 감사용. 지금은 저장하지 않는다 — 제재 근거는 Admin 의 {@code user_sanctions.note} 가 정본이다 */
	record StatusChangeRequest(String status, String reason) {
	}

	record InternalUserResponse(
			String userId, String status, String role, String walletAddress, String nickname, String handle) {

		static InternalUserResponse from(CurrentUserResult user) {
			return new InternalUserResponse(
					Long.toString(user.userId()), user.status().name(), user.role().name(),
					user.walletAddress(), user.nickname(), user.handle());
		}
	}
}
