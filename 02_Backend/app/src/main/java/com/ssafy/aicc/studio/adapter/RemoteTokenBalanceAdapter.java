package com.ssafy.aicc.studio.adapter;

import java.util.OptionalLong;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;
import com.ssafy.aicc.studio.application.TokenBalancePort;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteTokenBalanceAdapter implements TokenBalancePort {
	private final CurrentUserQueryService users;
	private final BlockchainRemoteClient blockchain;

	RemoteTokenBalanceAdapter(CurrentUserQueryService users, BlockchainRemoteClient blockchain) {
		this.users = users;
		this.blockchain = blockchain;
	}

	@Override
	public OptionalLong balanceOf(long userId) {
		CurrentUserResult user = users.findActiveUser(userId);
		if (user.walletAddress() == null || user.walletAddress().isBlank()) {
			return OptionalLong.empty();
		}
		try {
			return OptionalLong.of(blockchain.tokenBalance(user.walletAddress()).wholeTokens());
		} catch (RuntimeException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"토큰 잔액을 확인할 수 없습니다.");
		}
	}
}
