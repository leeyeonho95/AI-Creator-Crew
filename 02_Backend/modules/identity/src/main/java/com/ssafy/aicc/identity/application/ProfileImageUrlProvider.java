package com.ssafy.aicc.identity.application;

/**
 * 프로필 사진의 화면용 주소. 세션 응답({@code /api/users/me})과 로그인 응답이 쓴다.
 *
 * <p>포트로 둔 이유: 지금 사진은 Artwork 모듈의 저장소로 서명한다. Identity 모듈이 그 저장소를
 * 직접 알면 Identity 서비스를 떼어낼 수 없다. 전환기에는 {@code app} 이 구현하고, Identity 서비스는
 * {@code avatars/} 접두사 전용 어댑터로 구현한다({@code features/identity/msa-identity-service.md} §4.3).
 */
public interface ProfileImageUrlProvider {

	/** 사진이 없으면 null. 서명된 주소라 만료된다 */
	String urlOf(long userId);
}
