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
 * <p>구현은 {@code aicc.blockchain.enabled} 로 갈린다 — 켜면 {@code BlockchainGameRewardAdapter}
 * 가 {@code GameRewardService} 를 거쳐 {@code POST /ops/reward/game} 으로 보내고, 끄면
 * {@code NoopGameRewardPort} 가 {@code REWARD_NOT_CONNECTED} 만 돌려준다.
 *
 * <p><b>금액은 여기서 정해 넘긴다.</b> 컨트랙트가 난이도를 모르므로 {@code claimGameReward} 는
 * 금액을 그대로 받는다. 세션 보상({@code claimSessionReward})이 쌍 수만 받는 것과 다르다.
 */
public interface GameRewardPort {

	/**
	 * @param claimId 온체인 멱등키. {@code game_sessions.reward_claim_id}
	 * @param tokens  규칙대로 계산한 지급액. <b>금액은 오프체인이 정해 넘긴다</b> —
	 *                컨트랙트가 난이도를 모른다
	 */
	RewardOutcome grant(long claimId, long userId, int tokens);

	/**
	 * 제재(보상 차단)로 이 청구를 보내지 않는다(결정 #33). 끝난 상태로 적어 재전송이 집지 않게 한다. 장부가 없는 구현
	 * (체인 미연동)은 아무것도 하지 않는다.
	 */
	default void withheld(long claimId) {
	}
}
