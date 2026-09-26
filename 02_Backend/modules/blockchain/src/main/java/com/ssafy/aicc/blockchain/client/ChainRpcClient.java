package com.ssafy.aicc.blockchain.client;

import java.math.BigInteger;
import java.util.Optional;

public interface ChainRpcClient {

	Optional<RpcTransactionReceipt> getTransactionReceipt(String txHash);

	long getLatestBlockNumber();

	/**
	 * ERC-20 {@code balanceOf} 를 읽는다.
	 *
	 * <p><b>최소 단위 그대로 돌려준다.</b> CrewToken 은 18 decimals 라(`CrewToken.sol`
	 * {@code PAIR_REWARD_RATE = 2e18}) 10 T 만 있어도 {@code long} 을 넘는다. 사람이 세는
	 * 단위로 바꾸는 것은 부르는 쪽의 일이다.
	 */
	BigInteger tokenBalanceOf(String tokenAddress, String holderAddress);

	/**
	 * 이 사람이 이 작품의 프롬프트 열람권을 샀나. {@code PaidUnlock.hasAccess}.
	 *
	 * <p><b>구매는 서버를 거치지 않는다.</b> 사용자가 컨트랙트를 직접 부르고 토큰이 창작자에게
	 * 바로 간다. 그래서 「샀는지」는 체인에만 있고, 서버가 물어봐야만 알 수 있다.
	 * 전에는 묻지 않아서 <b>사고도 프롬프트를 못 봤다</b>(2026-09-23).
	 */
	boolean promptHasAccess(String unlockAddress, long workId, String buyerAddress);

	/**
	 * CrewToken 의 KST 기준 오늘 일자 번호. 일일 한도가 이 값으로 갈린다.
	 *
	 * <p><b>서버 시계로 계산하지 않는다.</b> 식은 같지만(`(block.timestamp + 9 hours) / 86400`)
	 * 자정 근처에서 한 칸 어긋나면 한도를 잘못 계산한다. 판정하는 쪽에서 읽는다.
	 */
	long tokenToday(String tokenAddress);

	/**
	 * 그 주소가 해당 일자에 이미 받은 보상. 최소 단위 그대로다.
	 *
	 * <p>{@code claimAccruedReward} 는 이 값을 올리지 않는다 — 가입 보상은 한도를 받지 않는다.
	 */
	BigInteger tokenDailyRewarded(String tokenAddress, String holderAddress, long day);

	/** 주소당 하루 상한. 최소 단위 그대로다. */
	BigInteger tokenDailyRewardCap(String tokenAddress);

	/**
	 * 투표 한 쌍당 지급액. 최소 단위 그대로다.
	 *
	 * <p>자바에도 「쌍당 2」가 있지만({@code RewardOutcome.confirmed}) 그것은 화면에 보여 줄
	 * 사람 단위 값이다. <b>한도 계산은 체인이 실제로 더할 금액이어야 한다</b> — 두 곳에 상수를
	 * 두면 한쪽만 바뀌었을 때 한도를 잘못 세고 트랜잭션이 거절된다.
	 */
	BigInteger tokenPairRewardRate(String tokenAddress);

	/**
	 * {@code MentoringEscrow.requests(id)} 의 상태 칸. 0 None, 1 Requested(아직 잠겨 있음), 2 Released, 3 Declined, 4 Refunded.
	 *
	 * <p>운영 재처리가 「돈이 아직 안 나갔다」를 확인하는 데 쓴다 — DB 의 요청 상태가 아니라 체인이 정본이다.
	 */
	int mentoringEscrowStatus(String escrowAddress, BigInteger escrowRequestId);
}
