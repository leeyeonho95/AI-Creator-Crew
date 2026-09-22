package com.ssafy.aicc.evaluation.game;

import com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome;

/**
 * 안목 게임 보상을 체인에 요청하는 포트.
 *
 * <p><b>투표의 {@link com.ssafy.aicc.evaluation.application.RewardPort} 를 안 건드린다.</b>
 * 거기에 메서드를 더하면 이미 있는 구현 둘({@code BlockchainRewardAdapter} ·
 * {@code NoopRewardPort}) 이 컴파일이 깨진다. 그쪽은 체인 담당이 들고 있는 코드라 따로 연다.
 *
 * <p><b>판마다 한 번이다. 문제마다가 아니다.</b> {@code CrewToken.claimGameReward} 가
 * {@code setId} 당 1회라 문제마다 부를 수 없다. 화면이 「문제마다 바로 적립」으로 적어 두었지만
 * 잔액이 실제로 움직이는 시점은 판이 끝날 때다.
 *
 * <p>지금 붙어 있는 것은 no-op 이다. 컨트랙트 쪽 {@code claimGameReward(player, setId, amount)}
 * 는 이미 있고 테스트도 있는데, 그걸 부르는 자바 창구가 없다
 * ({@code SessionRewardService} 는 쌍 수만 받는다). 체인 담당에게 요청해 둔 건이다.
 */
public interface GameRewardPort {

	/**
	 * @param claimId 온체인 멱등키. {@code game_sessions.reward_claim_id}
	 * @param tokens  규칙대로 계산한 지급액. <b>금액은 오프체인이 정해 넘긴다</b> —
	 *                컨트랙트가 난이도를 모른다
	 */
	RewardOutcome grant(long claimId, long userId, int tokens);
}
