package com.ssafy.aicc.identity.application;

/**
 * 지갑 최초 연결 뒤 가입 보상을 요청하는 방법. 지갑 연결이 커밋된 뒤에 부른다.
 *
 * <p>구현은 실행 모드마다 하나다.
 * <ul>
 *   <li>outbox 모드 — 아무것도 하지 않는다. 지갑 연결 트랜잭션 안에서 이미 이벤트가 기록됐고 relay 가
 *       보낸다({@code features/identity/msa-identity-service.md} §6.3 B3). Identity 서비스는 이 모드만 쓴다</li>
 *   <li>그 밖 — 전환기 {@code app} 의 기존 동작(로컬 블록체인 모듈 또는 원격 직접 호출)</li>
 * </ul>
 *
 * <p>구현은 지갑 연결 결과를 뒤집지 않는다. 보상 요청이 실패해도 예외를 밖으로 던지지 않는다.
 */
public interface SignupRewardTrigger {

	void walletLinked(long userId, String walletAddress);
}
