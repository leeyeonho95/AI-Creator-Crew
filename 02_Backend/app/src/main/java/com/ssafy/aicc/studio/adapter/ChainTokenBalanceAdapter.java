package com.ssafy.aicc.studio.adapter;

import java.math.BigInteger;
import java.util.OptionalLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.client.ChainRpcException;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;
import com.ssafy.aicc.studio.application.TokenBalancePort;

/**
 * 온체인 `balanceOf` 를 읽는다.
 *
 * <p>비어 있는 응답은 <b>체인을 안 쓰는 설정</b>(주소 미설정·지갑 미연결)에만 준다. RPC 장애는
 * 503으로 올린다 — 「모른다」로 뭉개면 장애 동안 유료 게이트가 사라진다.
 *
 * <p>잔액의 진실을 체인 하나로 유지한다. 오프체인 잔액 표를 두면 보상 지급(이미 온체인)과
 * 진실이 둘이 되고, 어긋났을 때 맞추는 일이 새로 생긴다. 소각도 사용자가 직접 서명하므로
 * 우리 표를 거치지 않는다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
class ChainTokenBalanceAdapter implements TokenBalancePort {

	private static final Logger log = LoggerFactory.getLogger(ChainTokenBalanceAdapter.class);

	/** CrewToken 은 18 decimals 다(`CrewToken.sol` PAIR_REWARD_RATE = 2e18). */
	private static final BigInteger ONE_TOKEN = BigInteger.TEN.pow(18);

	private final CurrentUserQueryService currentUserQueryService;
	private final ChainRpcClient chainRpcClient;
	private final BlockchainProperties properties;

	ChainTokenBalanceAdapter(
			CurrentUserQueryService currentUserQueryService,
			ChainRpcClient chainRpcClient,
			BlockchainProperties properties
	) {
		this.currentUserQueryService = currentUserQueryService;
		this.chainRpcClient = chainRpcClient;
		this.properties = properties;
	}

	@Override
	public OptionalLong balanceOf(long userId) {
		String tokenAddress = properties.contracts().crewTokenAddress();
		if (tokenAddress == null || tokenAddress.isBlank()) {
			// CONTRACT_TOKEN_ADDRESS 가 비었다. 잔액을 모르는 것이고 0이 아니다.
			return OptionalLong.empty();
		}
		CurrentUserResult user = currentUserQueryService.findActiveUser(userId);
		if (user.walletAddress() == null || user.walletAddress().isBlank()) {
			// 지갑을 연결하지 않았다. 체인에 물어볼 주소가 없다.
			return OptionalLong.empty();
		}

		try {
			BigInteger raw = chainRpcClient.tokenBalanceOf(tokenAddress, user.walletAddress());
			// 사람이 세는 단위로 내린다. 버림이므로 0.9 T 는 0 이다 - 살 수 없는 것이 맞다.
			return OptionalLong.of(raw.divide(ONE_TOKEN).longValueExact());
		} catch (ChainRpcException exception) {
			// 여기서 empty 를 주면 "잔액을 모른다"가 되어 유료 게이트가 통째로 사라진다.
			// 체인을 켜 두고 주소까지 넣은 환경에서 RPC 가 흔들리는 동안 무제한 생성이 열리는
			// 것보다, 잠깐 못 만드는 편이 낫다. 환불 경로가 없어 되돌릴 수도 없다.
			log.error("토큰 잔액 조회 실패 userId={}", userId, exception);
			throw new BusinessException(
					CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "토큰 잔액을 확인할 수 없습니다.");
		} catch (ArithmeticException exception) {
			// 10경 T 를 들고 있는 계정이다. 실제로는 일어나지 않지만 삼키지 않는다.
			log.error("토큰 잔액이 long 범위를 넘었습니다 userId={}", userId, exception);
			throw new BusinessException(
					CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "토큰 잔액을 확인할 수 없습니다.");
		}
	}
}
