package com.ssafy.aicc.mentoring.internal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.InternalApiKeys;
import com.ssafy.aicc.common.composition.MentorFragments.MentoringProfile;
import com.ssafy.aicc.common.composition.MentorFragments.SettingsPatch;
import com.ssafy.aicc.common.composition.WalletEntrySlice;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.mentoring.adapter.MentoringWalletEntriesQuery;
import com.ssafy.aicc.mentoring.service.MentorSettingsStore;
import com.ssafy.aicc.mentoring.service.MentoringPolicy;

/**
 * 내 프로필·내 설정·토큰 내역의 Mentoring 조각(6단계 정책 1·2). mentoring-service 에서 켜고 app 이 조립한다. app 은 멘토링 표를
 * 읽거나 쓰지 않는다.
 *
 * <p>키는 메서드 안에서 본다(결정 #37 과 같다). Gateway 는 {@code /internal/**} 을 막으므로 사설망에서만 온다.
 */
@RestController
@ConditionalOnProperty(prefix = "aicc.composition.internal", name = "enabled", havingValue = "true")
class MentoringInternalController {

	private final MentorSettingsStore settings;
	private final MentoringCounts counts;
	private final MentoringWalletEntriesQuery walletEntries;
	private final byte[] expectedKey;

	MentoringInternalController(
			MentorSettingsStore settings,
			MentoringCounts counts,
			MentoringWalletEntriesQuery walletEntries,
			@Value("${AICC_SERVICE_INTERNAL_KEY:}") String key
	) {
		this.settings = settings;
		this.counts = counts;
		this.walletEntries = walletEntries;
		this.expectedKey = InternalApiKeys.required(key, "mentoring profile");
	}

	@GetMapping("/internal/v1/users/{userId}/mentoring-profile")
	ApiResponse<MentoringProfile> profile(
			@PathVariable("userId") long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		requireUser(userId);
		return ApiResponse.of(profile(userId));
	}

	/** 보낸 칸만 바꾸고 바뀐 뒤의 조각을 돌려준다. 같은 값으로 다시 보내도 결과가 같다 */
	@PatchMapping("/internal/v1/users/{userId}/mentor-settings")
	@Transactional
	ApiResponse<MentoringProfile> updateSettings(
			@PathVariable("userId") long userId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody(required = false) SettingsPatch patch
	) {
		InternalApiKeys.check(expectedKey, key);
		requireUser(userId);
		if (patch == null
				|| (patch.price() != null
						&& (patch.price() < MentoringPolicy.MIN_PRICE || patch.price() > MentoringPolicy.MAX_PRICE))
				|| (patch.dailyLimit() != null && (patch.dailyLimit() < MentoringPolicy.MIN_DAILY_LIMIT
						|| patch.dailyLimit() > MentoringPolicy.MAX_DAILY_LIMIT))) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid mentor settings");
		}
		settings.update(userId, patch.price(), patch.dailyLimit(), patch.optedOut());
		return ApiResponse.of(profile(userId));
	}

	@GetMapping("/internal/v1/users/{userId}/mentoring-wallet-entries")
	ApiResponse<WalletEntrySlice> walletEntries(
			@PathVariable("userId") long userId,
			@RequestParam(name = "reason", required = false) String reason,
			@RequestParam(name = "limit", defaultValue = "50") int limit,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		InternalApiKeys.check(expectedKey, key);
		if (userId <= 0 || !WalletEntrySlice.validLimit(limit)
				|| (reason != null && !MentoringWalletEntriesQuery.REASONS.contains(reason))) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return ApiResponse.of(walletEntries.find(userId, reason, limit));
	}

	private MentoringProfile profile(long userId) {
		MentorSettingsStore.Settings saved = settings.find(userId);
		MentoringCounts.Counts counted = counts.find(userId);
		return new MentoringProfile(counted.asked(), counted.answered(), saved.price(), saved.dailyLimit(),
				saved.optedOut());
	}

	private static void requireUser(long userId) {
		if (userId <= 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
	}
}
