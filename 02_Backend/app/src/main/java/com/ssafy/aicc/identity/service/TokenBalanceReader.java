package com.ssafy.aicc.identity.service;

import java.math.BigInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.identity.application.CurrentUserResult;

/**
 * 화면에 보여 줄 토큰 잔액.
 *
 * <p><b>실패해도 화면은 떠야 한다.</b> {@code ChainTokenBalanceAdapter} 는 같은 실패를 503 으로
 * 올린다 — 그쪽은 생성 비용을 막는 유료 게이트라 「모른다」로 뭉개면 장애 동안 무제한 생성이
 * 열리기 때문이고, 옳다. 여기는 표시용이다. 체인이 흔들린다고 내 프로필과 토큰 내역이
 * 통째로 오류가 되면 안 된다.
 *
 * <p>프로필과 지갑이 <b>같은 값</b>을 보여야 해서 한 곳에 모은다. 각자 읽으면 한쪽만 고쳤을 때
 * 두 화면의 숫자가 갈린다.
 */
@Component
public class TokenBalanceReader {

	private static final Logger log = LoggerFactory.getLogger(TokenBalanceReader.class);

	/** CrewToken 은 18 decimals 다(`CrewToken.sol`). */
	private static final BigInteger ONE_TOKEN = BigInteger.TEN.pow(18);

	/**
	 * <b>둘 다 조건부 빈이다.</b> {@code BlockchainClientConfiguration} 이
	 * {@code @ConditionalOnProperty(aicc.blockchain.enabled=true)} 라, 체인을 끈 환경에서는
	 * {@code BlockchainProperties} 조차 없다. 필수로 받으면 그 환경의 컨텍스트가 통째로 못 뜬다.
	 */
	private final ObjectProvider<BlockchainProperties> propertiesProvider;
	private final ObjectProvider<ChainRpcClient> chainRpcClientProvider;

	public TokenBalanceReader(
			ObjectProvider<BlockchainProperties> propertiesProvider,
			ObjectProvider<ChainRpcClient> chainRpcClientProvider
	) {
		this.propertiesProvider = propertiesProvider;
		this.chainRpcClientProvider = chainRpcClientProvider;
	}

	/** 체인 미사용·지갑 미연결·조회 실패는 모두 0 이다. 화면에서는 셋이 같은 뜻이다. */
	public long balanceOf(CurrentUserResult user) {
		BlockchainProperties properties = propertiesProvider.getIfAvailable();
		ChainRpcClient chainRpcClient = chainRpcClientProvider.getIfAvailable();
		if (properties == null || chainRpcClient == null
				|| user.walletAddress() == null || user.walletAddress().isBlank()) {
			return 0L;
		}
		String tokenAddress = properties.contracts().crewTokenAddress();
		if (tokenAddress == null || tokenAddress.isBlank()) {
			return 0L;
		}
		try {
			BigInteger raw = chainRpcClient.tokenBalanceOf(tokenAddress, user.walletAddress());
			// 사람이 세는 단위로 내린다. 버림이므로 0.9 T 는 0 이다.
			return raw.divide(ONE_TOKEN).longValueExact();
		} catch (RuntimeException exception) {
			log.warn("토큰 잔액 조회 실패 — 0 으로 표시합니다 userId={}", user.userId(), exception);
			return 0L;
		}
	}
}
