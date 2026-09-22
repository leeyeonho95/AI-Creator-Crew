package com.ssafy.aicc.studio.application;

/**
 * 정산 응답(프론트 `SettleAckSchema`).
 *
 * @param confirmed         영수증까지 확인했나. false 면 화면이 {@code PENDING} 을 받는다
 * @param balanceAfterSpend 소비 뒤 가용 잔액. <b>모르면 null 이다</b> — 체인이 꺼져 있거나
 *                          지갑을 연결하지 않았거나 RPC 가 흔들린 경우다. 0 으로 뭉개면
 *                          화면이 「잔액 0」을 띄워 사용자가 없는 문제를 본다
 */
public record StudioSettleResult(boolean confirmed, Long balanceAfterSpend) {
}
