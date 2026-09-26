package com.ssafy.aicc.identity.service;

import com.ssafy.aicc.identity.application.UserPreferenceService.PreferencePatch;
import com.ssafy.aicc.identity.application.UserPreferenceService.Preferences;

/**
 * 내 정보 화면이 쓰는 Identity 계정 칸(설정·사진·닉네임)의 읽기·쓰기(MSA 6단계, 결정 #32). app 은 {@code users} 를 직접
 * 쓰지 않는다 — 같은 프로세스면 Identity 서비스를, MSA 스택이면 Identity 내부 API 를 부른다
 * ({@code aicc.identity.preferences.remote.enabled}).
 *
 * <p><b>트랜잭션 안에서 부르지 않는다.</b> 원격 구현은 HTTP 를 기다린다.
 */
public interface IdentityPreferences {

	/** @throws com.ssafy.aicc.common.error.BusinessException 사용자가 없으면 404 */
	Preferences find(long userId);

	/**
	 * @param nickname 비었거나 null 이면 그대로 둔다. 규칙 위반은 400, 중복은 409
	 */
	void update(long userId, String nickname, PreferencePatch patch);

	/** @param objectKey null 이면 지운다 */
	void changeProfileImage(long userId, String objectKey);
}
