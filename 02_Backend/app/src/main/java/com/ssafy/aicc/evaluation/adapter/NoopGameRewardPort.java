package com.ssafy.aicc.evaluation.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome;
import com.ssafy.aicc.evaluation.game.GameRewardPort;

/**
 * 블록체인을 끄고 띄울 때 쓰는 no-op. 투표의 {@code NoopRewardPort} 와 같은 자리, 같은 조건이다.
 *
 * <p><b>{@link BlockchainGameRewardAdapter} 와 배타적이어야 한다.</b> 둘 다 {@code @Component}
 * 인데 조건이 없으면 {@code GameRewardPort} 빈이 둘이 되어 기동이 깨진다. 조건을 지우려거든
 * 저쪽 조건도 함께 본다.
 *
 * <p>{@code matchIfMissing = true} 라 설정이 아예 없는 로컬·테스트 환경은 이쪽으로 뜬다. 그
 * 동안에도 판은 {@code game_sessions} 에 정상으로 쌓이고, 나중에 {@code reward_claim_id} 로
 * 다시 청구할 수 있다.
 */
@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain",
		name = {"enabled", "remote.enabled"},
		havingValue = "false",
		matchIfMissing = true
)
class NoopGameRewardPort implements GameRewardPort {

	@Override
	public RewardOutcome grant(long claimId, long userId, int tokens) {
		return RewardOutcome.notConnected();
	}
}
