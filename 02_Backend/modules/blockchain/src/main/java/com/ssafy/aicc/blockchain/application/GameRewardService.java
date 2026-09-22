package com.ssafy.aicc.blockchain.application;

/**
 * 안목 게임 세트 보상 요청 생성.
 *
 * <p><b>{@link SessionRewardService} 에 금액 인자를 더하지 않고 따로 둔 이유가 있다.</b> 둘은
 * 오프체인에서만 비슷하고 체인에서는 다른 함수다 — 세션은 {@code claimSessionReward(주소, 세션, 쌍수)},
 * 게임은 {@code claimGameReward(주소, 세트, 금액)} 이고 listener 경로도
 * {@code /ops/reward/session-claim} 과 {@code /ops/reward/game} 으로 갈린다. 재사용 방지 장부도
 * 컨트랙트 안에서 각각이다.
 *
 * <p>한 서비스에 금액을 얹으면 <b>기존 {@code SESSION_REWARD} 요청의 canonical payload 모양이
 * 바뀐다.</b> 이미 DB 에 쌓인 요청의 해시가 전부 어긋나므로 그 길은 쓸 수 없다.
 *
 * <p>금액은 <b>정수 토큰</b>이다. 현재 난이도별 단가는 2·5·9 T 이고 소수점이 필요한 적이 없다.
 * wei 환산은 listener 가 한다(18 decimals).
 */
public interface GameRewardService {

	/**
	 * 세트 하나의 보상 요청을 만든다. <b>멱등하다</b> — 같은 {@code claimId} 로 다시 부르면 새로
	 * 만들지 않고 기존 상태를 돌려준다.
	 *
	 * @param claimId      {@code reward_claim_id_seq} 에서 받은 공용 보상 식별자.
	 *                     투표 세션과 같은 시퀀스를 쓰므로 둘 사이에 값이 겹치지 않는다
	 * @param amountTokens 지급할 토큰 수(정수). 난이도별 단가를 부르는 쪽이 계산해 넘긴다
	 * @throws BlockchainIdempotencyConflictException 같은 {@code claimId} 가 <b>다른 금액이나
	 *                     다른 주소로</b> 이미 요청돼 있을 때. 조용히 덮어쓰지 않는다
	 */
	GameRewardResult request(long claimId, String walletAddress, int amountTokens);
}
