package com.ssafy.aicc.studio.adapter;

import java.util.OptionalLong;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.studio.application.TokenBalancePort;

/**
 * 로컬 체인과 원격 Blockchain Service가 모두 꺼져 있을 때의 {@link TokenBalancePort}.
 * 늘 "모른다"를 돌려준다.
 *
 * <p>0을 돌려주지 않는다. 0이면 잔액 검사가 전부 실패로 갈려 <b>로컬에서 화면을 붙일 수
 * 없다.</b> `NoopRewardPort` 가 보상 쪽에서 하는 판단과 같다.
 */
@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain",
		name = {"enabled", "remote.enabled"},
		havingValue = "false",
		matchIfMissing = true
)
class UnknownTokenBalanceAdapter implements TokenBalancePort {

	@Override
	public OptionalLong balanceOf(long userId) {
		return OptionalLong.empty();
	}
}
