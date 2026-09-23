package com.ssafy.aicc.identity.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.application.NicknameService;
import com.ssafy.aicc.identity.application.UserPreferenceService;
import com.ssafy.aicc.identity.application.UserPreferenceService.PreferencePatch;
import com.ssafy.aicc.identity.application.UserPreferenceService.Preferences;

/**
 * 계정 설정·프로필 사진 명령(MSA 6단계, 결정 #32). 내 정보 화면을 조립하는 쪽(전환기에는 app)이 {@code users} 를 직접 쓰지
 * 않고 이 API 를 부른다. 키는 메서드 안에서 본다 — {@link IdentityInternalController} 와 같은 규칙이다.
 *
 * <p>닉네임은 같은 요청에 실어 보낼 수 있다(화면의 설정 저장이 닉네임과 설정을 함께 보낸다). 닉네임 규칙 위반은 400
 * {@code VALIDATION_FAILED}, 중복은 409 {@code NICKNAME_ALREADY_EXISTS} 로 그대로 준다.
 */
@RestController
@RequestMapping("/internal/v1/users")
@ConditionalOnProperty(prefix = "aicc.identity.internal-api", name = "enabled", havingValue = "true")
class IdentityPreferencesInternalController {

	private final UserPreferenceService preferences;
	private final NicknameService nicknames;
	private final byte[] expectedKey;

	IdentityPreferencesInternalController(
			UserPreferenceService preferences,
			NicknameService nicknames,
			@Value("${aicc.identity.internal-api.key:}") String key
	) {
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for the identity internal API");
		}
		this.preferences = preferences;
		this.nicknames = nicknames;
		this.expectedKey = key.getBytes(StandardCharsets.UTF_8);
	}

	@GetMapping("/{userId}/preferences")
	ApiResponse<Preferences> find(
			@PathVariable("userId") long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		requireKey(key);
		return ApiResponse.of(load(userId));
	}

	/** 보낸 칸만 바꾼다. 닉네임이 있으면 먼저 바꾼다(규칙 위반이면 설정도 바꾸지 않는다) */
	@PatchMapping("/{userId}/preferences")
	ApiResponse<Preferences> update(
			@PathVariable("userId") long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody(required = false) PreferencesRequest request
	) {
		requireKey(key);
		Preferences current = load(userId);
		if (request == null) {
			return ApiResponse.of(current);
		}
		// ck_users_prompt_default 와 같은 값. 넘기면 제약 위반(500) 대신 400 이다
		if (request.promptDefault() != null && !java.util.Set.of("PUBLIC", "FOR_SALE", "PRIVATE").contains(request.promptDefault())) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "promptDefault must be PUBLIC, FOR_SALE or PRIVATE");
		}
		if (request.nickname() != null && !request.nickname().isBlank()) {
			nicknames.update(userId, request.nickname());
		}
		preferences.update(userId, new PreferencePatch(request.publicProfile(), request.rankVisible(),
				request.promptDefault(), request.notifyMentoringRequest(), request.notifyMentoringAnswer(),
				request.notifyTierChange(), request.notifyWeeklyDigest()));
		return ApiResponse.of(load(userId));
	}

	/** {@code objectKey} 가 null 이면 지운다. 객체는 부른 쪽이 이미 올렸다 */
	@PutMapping("/{userId}/profile-image")
	ApiResponse<Preferences> profileImage(
			@PathVariable("userId") long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody(required = false) ProfileImageRequest request
	) {
		requireKey(key);
		load(userId);
		String objectKey = request == null ? null : request.objectKey();
		if (objectKey != null && (objectKey.isBlank() || objectKey.length() > 1024 || objectKey.contains(".."))) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid objectKey");
		}
		preferences.changeProfileImage(userId, objectKey);
		return ApiResponse.of(load(userId));
	}

	private Preferences load(long userId) {
		if (userId <= 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "userId must be positive");
		}
		return preferences.find(userId)
				.orElseThrow(() -> new BusinessException(com.ssafy.aicc.identity.error.IdentityErrorCode.USER_NOT_FOUND));
	}

	private void requireKey(String key) {
		if (key == null || !MessageDigest.isEqual(expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
	}

	record PreferencesRequest(
			String nickname,
			Boolean publicProfile,
			Boolean rankVisible,
			String promptDefault,
			Boolean notifyMentoringRequest,
			Boolean notifyMentoringAnswer,
			Boolean notifyTierChange,
			Boolean notifyWeeklyDigest
	) {
	}

	record ProfileImageRequest(String objectKey) {
	}
}
