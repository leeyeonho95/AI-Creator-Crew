package com.ssafy.aicc.studio.application;

/**
 * 202 응답(프론트 `GenerateAckSchema`).
 *
 * @param balanceAfterHold 홀드를 뺀 가용 잔액. <b>잔액을 모르면 0이다</b> — 프론트 계약이
 *                         {@code z.number()} 라 null을 못 받는다. 체인 미연동 상태에서는
 *                         화면에 0으로 보이며, 이는 알려진 한계다(구현 계획 3-1)
 */
public record StudioGenerateResult(String jobId, int holdAmount, long balanceAfterHold) {
}
