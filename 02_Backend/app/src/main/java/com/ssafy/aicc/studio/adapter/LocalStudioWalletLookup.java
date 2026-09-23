package com.ssafy.aicc.studio.adapter;

import java.util.Optional;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.studio.application.StudioWalletLookup;

/**
 * 같은 프로세스의 app 에서 지갑을 Identity 조회 서비스로 읽는다(MSA 5단계). studio-service 는 Identity 내부 API 로
 * 읽는다({@code RemoteStudioWalletLookup}). 없는 사용자 401·비활성 403 은 {@link CurrentUserQueryService} 가 낸다.
 */
@Component
class LocalStudioWalletLookup implements StudioWalletLookup {

	private final CurrentUserQueryService users;

	LocalStudioWalletLookup(CurrentUserQueryService users) {
		this.users = users;
	}

	@Override
	public Optional<String> activeWallet(long userId) {
		String wallet = users.findActiveUser(userId).walletAddress();
		return wallet == null || wallet.isBlank() ? Optional.empty() : Optional.of(wallet);
	}
}
