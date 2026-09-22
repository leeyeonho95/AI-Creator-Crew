package com.ssafy.aicc.evaluation.adapter;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome;
import com.ssafy.aicc.evaluation.game.GameRewardPort;

/**
 * 게임 보상 연동 전까지 쓰는 no-op. 투표의 {@code NoopRewardPort} 와 같은 자리다.
 *
 * <p>컨트랙트에는 {@code claimGameReward(player, setId, amount)} 가 이미 있고 테스트도 있다.
 * 없는 것은 <b>그걸 부르는 자바 창구</b>다 — {@code SessionRewardService} 는 쌍 수만 받아서
 * 금액을 컨트랙트가 계산하는데, 게임은 난이도별로 2·5·9 T 라 그 길로는 못 간다.
 * 금액을 직접 받는 메서드를 체인 담당에게 요청해 두었다 (2026-09-21).
 *
 * <p>그때까지 판은 {@code game_sessions} 에 정상으로 쌓인다. 창구가 열리면 이 클래스를
 * 진짜 어댑터로 바꾸기만 하면 된다 — 밀린 판은 {@code reward_claim_id} 로 다시 청구할 수 있다.
 */
@Component
class NoopGameRewardPort implements GameRewardPort {

	@Override
	public RewardOutcome grant(long claimId, long userId, int tokens) {
		return RewardOutcome.notConnected();
	}
}
