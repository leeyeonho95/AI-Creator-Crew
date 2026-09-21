package com.ssafy.aicc.identity.service;

import java.time.Instant;
import java.util.List;

/**
 * 토큰 내역을 <b>이미 기록하고 있는 것에서 조립한다.</b>
 *
 * <p>원장 표를 새로 만들지 않는다. `wallet-address-design.md` 가 「오프체인 잔액 표를 두지
 * 않는다, 온체인 {@code balanceOf} 가 정본」으로 못박았고 그 결정을 지킨다.
 * 금액이 전부 결정적이라 조립이 가능하다 —
 * 가입 40({@code AccruedRewardPayload}), 투표 {@code 쌍 × 2}({@code RewardOutcome.confirmed}),
 * 생성 {@code hold_amount}.
 */
public interface MyWalletQuery {

	/** 최신순. 페이지는 1부터 센다. */
	List<Entry> page(long userId, String walletAddress, String reason, int page, int size);

	Totals totals(long userId, String walletAddress, String reason);

	/**
	 * @param amount 받으면 양수, 쓰면 음수
	 * @param txHash 온체인에 올라간 것만. 없으면 오프체인 적립이다
	 */
	record Entry(String id, String reason, long amount, Instant at, String txHash) {
	}

	/**
	 * @param earned 필터와 무관한 전체 적립. 화면 위쪽 요약이 쓴다
	 * @param spent  〃 소비. <b>양수</b>로 준다
	 * @param total  필터를 적용한 행 수. 페이지 수 계산용이다
	 */
	record Totals(long earned, long spent, long total) {
	}
}
