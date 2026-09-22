package com.ssafy.aicc.studio.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.studio.application.TokenSpendPort;

/**
 * 체인이 꺼져 있을 때의 {@link TokenSpendPort}. 늘 거절한다.
 *
 * <p><b>{@link UnknownTokenBalanceAdapter} 와 판단이 반대다.</b> 잔액은 모르면 막지 않는다 —
 * 로컬에서 화면을 붙일 수 있어야 하고, 못 막아도 잃는 것이 없다. 정산은 다르다.
 * 확인할 수 없는데 통과시키면 <b>아무 해시로나 홀드가 풀린다.</b>
 *
 * <p>로컬에서 정산까지 보려면 체인을 켜야 한다. 그 편이 맞다 — 정산은 토큰이 실제로
 * 줄어드는 지점이라 「대충 되는 것」이 있으면 안 된다.
 */
@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain",
		name = "enabled",
		havingValue = "false",
		matchIfMissing = true
)
class UnverifiableTokenSpendAdapter implements TokenSpendPort {

	@Override
	public Verdict verify(long userId, String txHash, int requiredTokens) {
		return Verdict.REJECTED;
	}
}
