package com.ssafy.aicc.identity.service;

import java.math.BigInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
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
	 * 로컬 RPC 빈 둘은 조건부다. {@code BlockchainClientConfiguration} 이
	 * {@code @ConditionalOnProperty(aicc.blockchain.enabled=true)} 라, 체인을 끈 환경에서는
	 * {@code BlockchainProperties} 조차 없다. 필수로 받으면 그 환경의 컨텍스트가 통째로 못 뜬다.
	 */
	private final ObjectProvider<BlockchainProperties> propertiesProvider;
	private final ObjectProvider<ChainRpcClient> chainRpcClientProvider;
	private final ObjectProvider<BlockchainRemoteClient> remoteClientProvider;

	public TokenBalanceReader(
			ObjectProvider<BlockchainProperties> propertiesProvider,
			ObjectProvider<ChainRpcClient> chainRpcClientProvider,
			ObjectProvider<BlockchainRemoteClient> remoteClientProvider
	) {
		this.propertiesProvider = propertiesProvider;
		this.chainRpcClientProvider = chainRpcClientProvider;
		this.remoteClientProvider = remoteClientProvider;
	}

	/**
	 * 온체인 잔액. <b>모르면 null 이다.</b>
	 *
	 * <p>전에는 셋(체인 미사용·지갑 미연결·조회 실패)을 모두 0 으로 내렸다. 그런데 0 은
	 * 「없다」이고 null 은 「모른다」라서, 지갑을 안 붙인 사람의 지갑 화면이 <b>「잔액 0 T」
	 * 옆에 「받은 것 +1,574」</b>를 나란히 띄웠다 — 토큰이 사라진 것으로 읽힌다.
	 *
	 * <p>같은 값을 {@code /api/tokens/balance} 는 이미 null 로 준다. 네브바와 작업실은
	 * 그걸 받아 「—」로 그리는데 지갑만 0 으로 단정하고 있었다. 셋을 맞춘다.
	 */
	public Long balanceOf(CurrentUserResult user) {
		if (user.walletAddress() == null || user.walletAddress().isBlank()) return null;
		BlockchainRemoteClient remote = remoteClientProvider.getIfAvailable();
		if (remote != null) {
			try {
				return remote.tokenBalance(user.walletAddress()).wholeTokens();
			} catch (RuntimeException exception) {
				log.warn("토큰 잔액 조회 실패 — 모른다로 표시합니다 userId={}", user.userId(), exception);
				return null;
			}
		}
		BlockchainProperties properties = propertiesProvider.getIfAvailable();
		ChainRpcClient chainRpcClient = chainRpcClientProvider.getIfAvailable();
		if (properties == null || chainRpcClient == null) {
			return null;
		}
		String tokenAddress = properties.contracts().crewTokenAddress();
		if (tokenAddress == null || tokenAddress.isBlank()) {
			return null;
		}
		try {
			BigInteger raw = chainRpcClient.tokenBalanceOf(tokenAddress, user.walletAddress());
			// 사람이 세는 단위로 내린다. 버림이므로 0.9 T 는 0 이다.
			return raw.divide(ONE_TOKEN).longValueExact();
		} catch (RuntimeException exception) {
			log.warn("토큰 잔액 조회 실패 — 모른다로 표시합니다 userId={}", user.userId(), exception);
			return null;
		}
	}
}
