package com.ssafy.aicc.admin.service;

import com.ssafy.aicc.identity.domain.UserSanctionStatus;

/**
 * 제재 명령(결정 #35). 제재 정책은 Identity 소유다 — 관리자 화면은 판정을 Identity 에 맡기고 목록·응답만 조립한다. 같은
 * 프로세스면 Identity 서비스를, MSA 스택이면 Identity 내부 API 를 부른다({@code aicc.identity.sanctions.remote.enabled}).
 *
 * <p><b>트랜잭션 안에서 부르지 않는다.</b> 원격 구현은 HTTP 를 기다린다.
 */
public interface IdentitySanctions {

	/** @throws com.ssafy.aicc.common.error.BusinessException 없는 사용자면 404 */
	void apply(long userId, UserSanctionStatus status, String note, long adminId);
}
