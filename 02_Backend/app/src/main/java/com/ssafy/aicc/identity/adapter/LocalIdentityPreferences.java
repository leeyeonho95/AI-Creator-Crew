package com.ssafy.aicc.identity.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.application.NicknameService;
import com.ssafy.aicc.identity.application.UserPreferenceService;
import com.ssafy.aicc.identity.application.UserPreferenceService.PreferencePatch;
import com.ssafy.aicc.identity.application.UserPreferenceService.Preferences;
import com.ssafy.aicc.identity.service.IdentityPreferences;

/** 같은 프로세스(app 단독)의 {@link IdentityPreferences} — Identity 모듈 서비스를 바로 부른다 */
@Component
@ConditionalOnProperty(prefix = "aicc.identity.preferences.remote", name = "enabled", havingValue = "false",
		matchIfMissing = true)
class LocalIdentityPreferences implements IdentityPreferences {

	private final UserPreferenceService preferences;
	private final NicknameService nicknames;

	LocalIdentityPreferences(UserPreferenceService preferences, NicknameService nicknames) {
		this.preferences = preferences;
		this.nicknames = nicknames;
	}

	@Override
	public Preferences find(long userId) {
		return preferences.find(userId).orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
	}

	@Override
	public void update(long userId, String nickname, PreferencePatch patch) {
		if (nickname != null && !nickname.isBlank()) {
			nicknames.update(userId, nickname);
		}
		preferences.update(userId, patch);
	}

	@Override
	public void changeProfileImage(long userId, String objectKey) {
		preferences.changeProfileImage(userId, objectKey);
	}
}
