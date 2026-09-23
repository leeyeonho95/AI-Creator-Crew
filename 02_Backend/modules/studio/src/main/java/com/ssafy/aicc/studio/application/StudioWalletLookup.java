package com.ssafy.aicc.studio.application;

import java.util.Optional;

/**
 * 생성·정산에 쓸 사용자 지갑(MSA 5단계). 사용자와 지갑은 Identity 소유다 — 같은 프로세스의 app 은 Identity 조회
 * 서비스로, studio-service 는 Identity 내부 API({@code GET /internal/v1/users/{userId}})로 읽는다.
 *
 * <p>판정은 두 구현이 같다: 사용자가 없으면 401 {@code UNAUTHENTICATED}, 활성이 아니면 403 {@code FORBIDDEN}, 확인할
 * 수 없으면 503 {@code EXTERNAL_SERVICE_UNAVAILABLE}.
 *
 * <p><b>트랜잭션 안에서 부르지 않는다.</b> 원격 구현은 HTTP 를 기다린다.
 */
public interface StudioWalletLookup {

	/** @return 활성 사용자의 지갑. 지갑을 연결하지 않았으면 비어 있다 */
	Optional<String> activeWallet(long userId);
}
