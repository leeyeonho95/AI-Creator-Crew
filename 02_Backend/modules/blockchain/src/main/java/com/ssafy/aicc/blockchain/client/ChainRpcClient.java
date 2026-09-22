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
}
