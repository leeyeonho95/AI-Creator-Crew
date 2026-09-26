package com.ssafy.aicc.identity.service;

import java.time.Instant;
import java.util.List;

/**
 * 토큰 내역 화면(프론트 `WalletSchema`).
 *
 * @param balance <b>온체인 {@code balanceOf} 다.</b> 아래 행들의 누계가 아니다 —
 *                사용자가 지갑에서 직접 전송하면 둘이 갈린다. 잔액의 정본은 체인이다.
 *                <b>모르면 null 이다</b> — 0(없다)과 다르다
 * @param unavailable 응답하지 않아 빠진 조각(결정 #37). 비어 있으면 전부 모았다
 */
public record MyWalletView(
		Long balance,
		long earned,
		long spent,
		String walletAddress,
		List<Row> items,
		long total,
		int page,
		int size,
		List<String> unavailable
) {

	/**
	 * @param balanceAfter <b>우리가 기록한 것의 누계</b>다. 체인의 그 시점 실제 잔액과 다를 수 있다
	 */
	public record Row(String id, String reason, long amount, long balanceAfter, Instant at, String txHash) {
	}
}
