package com.ssafy.aicc.identity.dto;

import java.time.Instant;
import java.util.List;

import com.ssafy.aicc.identity.service.MyWalletView;

/** 프론트 `WalletSchema` 그대로다. */
public record MyWalletResponse(
		long balance,
		long earned,
		long spent,
		String walletAddress,
		List<Row> items,
		long total,
		int page,
		int size
) {

	public record Row(String id, String reason, long amount, long balanceAfter, Instant at, String txHash) {
	}

	public static MyWalletResponse from(MyWalletView view) {
		return new MyWalletResponse(
				view.balance(), view.earned(), view.spent(), view.walletAddress(),
				view.items().stream()
						.map(row -> new Row(row.id(), row.reason(), row.amount(),
								row.balanceAfter(), row.at(), row.txHash()))
						.toList(),
				view.total(), view.page(), view.size());
	}
}
