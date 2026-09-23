package com.ssafy.aicc.evaluation.game;

/**
 * 끝난 판을 남기고 보상 멱등키를 받는다. app 이 {@code game_sessions} 에 쓴다.
 *
 * <p><b>왜 판이 끝날 때만 기록하나.</b> 진행 중인 판은 Redis 에만 있으면 된다. 남겨 둘 값이
 * 생기는 순간은 보상이 걸리는 순간뿐이고, 그건 판이 끝날 때다. 투표가 첫 pick 에서만
 * {@code play_sessions} 를 만드는 것과 같은 판단이다.
 */
public interface FinishedGamePort {

	/**
	 * 한 판을 기록하고 {@code reward_claim_id} 를 발급한다.
	 *
	 * <p><b>같은 판을 두 번 넣어도 같은 키를 준다.</b> 마지막 채점 응답이 네트워크에서 날아가
	 * 화면이 다시 보내는 경우가 있다. 키가 새로 나가면 토큰이 두 번 나간다.
	 *
	 * <p>키는 {@code reward_claim_id_seq} 에서 나온다 — {@code play_sessions} 와 같은 시퀀스다.
	 * {@code CrewToken.claimGameReward} 의 {@code setId} 가 {@code claimSessionReward} 의
	 * {@code sessionId} 와 같은 키 공간이라 번호가 겹치면 안 된다 (결정 D16).
	 *
	 * @return 이 판의 {@code reward_claim_id}
	 */
	long record(GameSessionState finished);
}
