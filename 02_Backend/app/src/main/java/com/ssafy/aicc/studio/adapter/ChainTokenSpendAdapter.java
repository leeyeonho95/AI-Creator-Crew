package com.ssafy.aicc.studio.adapter;

import java.math.BigInteger;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.application.TokenSpendEventDecoder;
import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.client.ChainRpcException;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;
import com.ssafy.aicc.studio.application.TokenSpendPort;

/**
 * 소각 영수증 확인. {@link ChainTokenBalanceAdapter} 와 같은 자리의 어댑터다.
 *
 * <p>검증은 넷이다 — 하나라도 빠지면 새는 자리가 생긴다.
 *
 * <ol>
 *   <li>영수증이 <b>성공</b>인가 — 되돌려진 트랜잭션으로 정산하면 안 된다</li>
 *   <li>{@code to} 가 <b>우리 토큰 컨트랙트</b>인가 — 아무 컨트랙트나 부른 해시를 못 쓰게</li>
 *   <li>{@code Spent.from} 이 <b>이 사용자의 지갑</b>인가 — 남의 소각을 가로채지 못하게</li>
 *   <li>{@code Spent.amount} 가 <b>홀드 이상</b>인가 — 1T 태우고 3T 짜리를 정산하지 못하게</li>
 * </ol>
 *
 * <p>2번과 3번은 {@link TokenSpendEventDecoder} 가 로그를 고르면서 함께 본다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
class ChainTokenSpendAdapter implements TokenSpendPort {

	private static final Logger log = LoggerFactory.getLogger(ChainTokenSpendAdapter.class);

	/** CrewToken 은 18 decimals 다. 홀드는 사람이 세는 단위라 여기서 올린다. */
	private static final BigInteger ONE_TOKEN = BigInteger.TEN.pow(18);

	private final CurrentUserQueryService users;
	private final ChainRpcClient chain;
	private final TokenSpendEventDecoder decoder;
	private final BlockchainProperties properties;

	ChainTokenSpendAdapter(
			CurrentUserQueryService users,
			ChainRpcClient chain,
			TokenSpendEventDecoder decoder,
			BlockchainProperties properties
	) {
		this.users = users;
		this.chain = chain;
		this.decoder = decoder;
		this.properties = properties;
	}

	@Override
	public Verdict verify(long userId, String txHash, int requiredTokens) {
		String tokenAddress = properties.contracts().crewTokenAddress();
		if (tokenAddress == null || tokenAddress.isBlank()) {
			// 토큰 주소를 모르면 어떤 로그가 우리 것인지 가릴 수 없다. 통과시키면
			// 아무 해시로나 정산이 된다 — 확인할 수 없으면 거절한다.
			log.warn("CONTRACT_TOKEN_ADDRESS 가 없어 소각을 확인할 수 없다");
			return Verdict.REJECTED;
		}
		CurrentUserResult user = users.findActiveUser(userId);
		if (user.walletAddress() == null || user.walletAddress().isBlank()) {
			// 지갑이 없으면 그 사람의 소각인지 가릴 수 없다.
			log.warn("지갑이 연결되지 않아 소각을 확인할 수 없다 userId={}", userId);
			return Verdict.REJECTED;
		}

		Optional<RpcTransactionReceipt> found;
		try {
			found = chain.getTransactionReceipt(txHash);
		} catch (ChainRpcException exception) {
			// **RPC 가 흔들린 것이지 트랜잭션이 틀린 것이 아니다.** 거절하면 멀쩡한 소각이
			// 버려지고 사용자는 이미 태운 토큰을 돌려받을 길이 없다. 기다리는 쪽이 맞다.
			log.warn("소각 영수증 조회 실패 tx={} — 대기로 둔다", txHash, exception);
			return Verdict.PENDING;
		}
		if (found.isEmpty()) {
			// 아직 블록에 안 들어갔다. 정상 경로다.
			return Verdict.PENDING;
		}

		RpcTransactionReceipt receipt = found.get();
		if (!receipt.successful()) {
			log.warn("되돌려진 트랜잭션으로 정산 시도 tx={}", txHash);
			return Verdict.REJECTED;
		}

		Optional<BigInteger> spent =
				decoder.findSpentAmount(receipt, tokenAddress, user.walletAddress());
		if (spent.isEmpty()) {
			// 우리 토큰의 Spent 가 아니거나, reason 이 다르거나, 남의 소각이다.
			log.warn("맞는 Spent 로그가 없다 tx={} userId={}", txHash, userId);
			return Verdict.REJECTED;
		}

		BigInteger required = BigInteger.valueOf(requiredTokens).multiply(ONE_TOKEN);
		if (spent.get().compareTo(required) < 0) {
			log.warn("소각량이 홀드보다 적다 tx={} spent={} required={}", txHash, spent.get(), required);
			return Verdict.REJECTED;
		}
		return Verdict.CONFIRMED;
	}
}
