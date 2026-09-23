package com.ssafy.aicc.studio.adapter;

import java.util.Optional;
import java.util.OptionalLong;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.studio.application.StudioWalletLookup;
import com.ssafy.aicc.studio.application.TokenBalancePort;

/** 지갑은 Identity 에서, 잔액은 Blockchain Service 에서 읽는다. 둘 다 트랜잭션 밖에서 부른다 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteTokenBalanceAdapter implements TokenBalancePort {

	private final StudioWalletLookup wallets;
	private final StudioBlockchainClient blockchain;

	RemoteTokenBalanceAdapter(StudioWalletLookup wallets, StudioBlockchainClient blockchain) {
		this.wallets = wallets;
		this.blockchain = blockchain;
	}

	@Override
	public OptionalLong balanceOf(long userId) {
		Optional<String> wallet = wallets.activeWallet(userId);
		if (wallet.isEmpty()) {
			return OptionalLong.empty();
		}
		try {
			return OptionalLong.of(blockchain.tokenBalance(wallet.get()));
		} catch (RuntimeException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"토큰 잔액을 확인할 수 없습니다.");
		}
	}
}
