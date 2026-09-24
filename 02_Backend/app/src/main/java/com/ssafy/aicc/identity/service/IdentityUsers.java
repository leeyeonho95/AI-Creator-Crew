package com.ssafy.aicc.identity.service;

import java.util.Optional;

import com.ssafy.aicc.identity.application.CurrentUserResult;

/**
 * app 이 사용자(계정·지갑·handle)를 읽는 창구(6단계 정책 1). app 단독이면 같은 프로세스의 {@code CurrentUserQueryService} 를,
 * MSA 스택({@code aicc.identity.remote.enabled})이면 Identity 내부 API({@code GET /internal/v1/users/{id}})를 쓴다 — app 전용 DB
 * 계정은 {@code identity} schema 를 읽지 못한다.
 */
public interface IdentityUsers {

	/**
	 * @throws com.ssafy.aicc.common.error.BusinessException 없는 사용자 401 {@code UNAUTHENTICATED}, 활동 중이 아니면 403
	 *                                                       {@code FORBIDDEN}, Identity 가 응답하지 않으면 503
	 */
	CurrentUserResult findActiveUser(long userId);

	/** 상태와 무관하게 읽는다. 없으면 비어 있다. Identity 가 응답하지 않으면 503 */
	Optional<CurrentUserResult> findUser(long userId);
}
