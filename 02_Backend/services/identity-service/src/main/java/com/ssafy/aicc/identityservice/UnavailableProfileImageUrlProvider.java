package com.ssafy.aicc.identityservice;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.application.ProfileImageUrlProvider;

/**
 * 커밋 4c 전까지의 임시 구현. 사진 주소를 늘 비워 돌려준다.
 *
 * <p>사진을 올린 사람도 identity-service 의 {@code /api/users/me} 에서는 사진이 비어 보인다.
 * {@code avatars/} 전용 저장소 어댑터(§4.3)가 들어오면 이 클래스를 지운다.
 * 이 상태로 Gateway 의 {@code /api/users/me} 를 identity-service 로 돌리지 않는다.
 */
@Component
class UnavailableProfileImageUrlProvider implements ProfileImageUrlProvider {

	@Override
	public String urlOf(long userId) {
		return null;
	}
}
