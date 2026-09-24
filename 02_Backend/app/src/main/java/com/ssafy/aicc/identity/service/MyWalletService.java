package com.ssafy.aicc.identity.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;

/**
 * 토큰 내역(SC-26).
 *
 * <p>잔액은 {@link MyProfileService} 와 <b>같은 경로</b>로 체인에서 읽는다. 원장 누계를
 * 잔액이라고 부르지 않는다 — 사용자가 지갑에서 직접 전송하면 그 순간 거짓말이 된다.
 */
@Service
public class MyWalletService {

	/** 화면이 한 쪽에 10줄을 건다(`WALLET_SIZE`). 그보다 크게 요청해도 여기서 막는다. */
	private static final int MAX_SIZE = 50;
	private static final int DEFAULT_SIZE = 10;

	private final CurrentUserQueryService currentUserQueryService;
	private final MyWalletQuery walletQuery;
	private final TokenBalanceReader balanceReader;

	public MyWalletService(
			CurrentUserQueryService currentUserQueryService,
			MyWalletQuery walletQuery,
			TokenBalanceReader balanceReader
	) {
		this.currentUserQueryService = currentUserQueryService;
		this.walletQuery = walletQuery;
		this.balanceReader = balanceReader;
	}

	public MyWalletView get(long userId, String reason, Integer page, Integer size) {
		CurrentUserResult user = currentUserQueryService.findActiveUser(userId);
		int pageNumber = page == null || page < 1 ? 1 : page;
		int pageSize = size == null || size < 1 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);

		MyWalletQuery.Result result = walletQuery.load(userId, user.walletAddress(), reason, pageNumber, pageSize);
		MyWalletQuery.Totals totals = result.totals();

		return new MyWalletView(
				balanceReader.balanceOf(user),
				totals.earned(),
				totals.spent(),
				user.walletAddress(),
				withRunningBalance(result.entries(), totals, pageNumber, reason, complete(result.unavailable())),
				totals.total(),
				pageNumber,
				pageSize,
				result.unavailable());
	}

	/**
	 * 행마다 그 시점의 누계를 붙인다.
	 *
	 * <p>목록이 최신순이므로 <b>아래에서 위로</b> 더해 올라간다. 첫 쪽의 맨 윗줄 누계가
	 * 전체 합({@code earned - spent})이고, 한 줄 내려갈 때마다 그 줄의 금액을 뺀다.
	 *
	 * <p><b>필터가 걸리면 누계를 내지 않는다(0).</b> 일부만 골라 놓고 누계를 그리면
	 * 「생성만 봤더니 잔액이 음수」가 된다. 뒷쪽도 마찬가지 이유로 앞쪽 합을 알 수 없으니
	 * 첫 쪽에서만 계산한다. 조각 하나가 응답하지 않았을 때도(부분 응답, 결정 #37) 합이 모자라니 내지 않는다.
	 */
	/** 금액 조각이 다 모였는가. 해시 조회만 실패한 것({@code CHAIN_HASH})은 금액과 무관하다 */
	private static boolean complete(List<String> unavailable) {
		return unavailable.stream().allMatch("CHAIN_HASH"::equals);
	}

	private static List<MyWalletView.Row> withRunningBalance(
			List<MyWalletQuery.Entry> entries, MyWalletQuery.Totals totals,
			int page, String reason, boolean complete) {
		boolean computable = reason == null && page == 1 && complete;
		long running = totals.earned() - totals.spent();
		List<MyWalletView.Row> rows = new ArrayList<>(entries.size());
		for (MyWalletQuery.Entry entry : entries) {
			long after = computable ? running : 0L;
			rows.add(new MyWalletView.Row(
					entry.id(), entry.reason(), entry.amount(), after, entry.at(), entry.txHash()));
			running -= entry.amount();
		}
		return rows;
	}
}
