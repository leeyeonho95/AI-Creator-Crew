package com.ssafy.aicc.studio.application;

import java.util.OptionalLong;

/**
 * 사용자의 온체인 토큰 잔액. 홀드는 빼지 않은 값이다 — 가용 잔액 계산은
 * {@link StudioGenerateService} 가 활성 홀드를 빼서 한다.
 *
 * <p>비어 있으면 <b>잔액을 모른다</b>는 뜻이다(체인 미연동, 지갑 미연결,
 * `CONTRACT_TOKEN_ADDRESS` 미설정, RPC 실패). 0과 구분해야 한다 — 0으로 뭉개면
 * 체인이 꺼진 로컬에서 생성이 전부 막힌다.
 */
public interface TokenBalancePort {

	OptionalLong balanceOf(long userId);
}
