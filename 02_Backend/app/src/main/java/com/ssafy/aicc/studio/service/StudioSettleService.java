package com.ssafy.aicc.studio.service;

import java.time.Clock;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataIntegrityViolationException;

import com.ssafy.aicc.blockchain.application.SpentEventDecoder;
import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;
import com.ssafy.aicc.studio.application.TokenBalanceQueryService;
import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.studio.domain.StudioJobStatus;
import com.ssafy.aicc.studio.repository.StudioGenerateJobRepository;

/**
 * 소각 정산(기술 스펙 6-3-1 의 4a). 잡힌 홀드를 확정 차감으로 바꾼다.
 *
 * <p><b>이게 없어서 생긴 일.</b> 화면은 그림이 나온 뒤 사용자 지갑으로 토큰을 태우고
 * {@code POST /api/studio/jobs/{id}/settle} 을 불렀는데 그 엔드포인트가 서버에 없었다.
 * 404 가 나면서 화면은 「만들지 못했습니다」를 띄우고 그림을 버렸고, <b>토큰은 이미 체인에서
 * 빠져나간 뒤</b>였다. 게다가 홀드가 30분 동안 그대로 남아 잔액이 두 번 깎여 보였다.
 *
 * <p><b>화면 말을 믿지 않는다.</b> 소각은 사용자의 지갑이 보낸 트랜잭션이라 우리 릴레이어의
 * {@code blockchain_requests} 에 행이 없다. 해시만 받고 닫아주면 아무 해시나 보내
 * 홀드를 공짜로 풀 수 있다 — 소각 없이 무한히 생성하는 길이 된다. 로컬 모드에서는
 * 영수증을 직접 읽고, 원격 모드에서는 Blockchain Service가 「누가·얼마를·무슨 사유로」를
 * 확인한다({@link SpentEventDecoder}).
 *
 * <p><b>여러 모듈을 조립하므로 app 에 둔다.</b> 잡은 studio, 영수증은 blockchain, 지갑 주소는
 * identity 에 있고 도메인 모듈끼리는 Gradle 의존이 막혀 있다.
 */
@Service
public class StudioSettleService {

	private final StudioGenerateJobRepository jobRepository;
	private final CurrentUserQueryService currentUserQueryService;
	private final SpentEventDecoder spentEventDecoder;
	/**
	 * <b>조건부 빈이다.</b> {@code BlockchainClientConfiguration} 이
	 * {@code aicc.blockchain.enabled=true} 일 때만 만든다. 필수로 받으면 체인을 끈 환경의
	 * 컨텍스트가 통째로 못 뜬다({@code TokenBalanceReader} 와 같은 이유).
	 */
	private final ObjectProvider<BlockchainProperties> propertiesProvider;
	private final ObjectProvider<ChainRpcClient> chainRpcClientProvider;
	private final ObjectProvider<BlockchainRemoteClient> remoteClientProvider;
	private final StudioSettleTransaction transaction;
	private final TokenBalanceQueryService tokenBalanceQueryService;
	private final Clock clock;

	public StudioSettleService(
			StudioGenerateJobRepository jobRepository,
			CurrentUserQueryService currentUserQueryService,
			SpentEventDecoder spentEventDecoder,
			ObjectProvider<BlockchainProperties> propertiesProvider,
			ObjectProvider<ChainRpcClient> chainRpcClientProvider,
			ObjectProvider<BlockchainRemoteClient> remoteClientProvider,
			StudioSettleTransaction transaction,
			TokenBalanceQueryService tokenBalanceQueryService,
			Clock clock
	) {
		this.jobRepository = jobRepository;
		this.currentUserQueryService = currentUserQueryService;
		this.spentEventDecoder = spentEventDecoder;
		this.propertiesProvider = propertiesProvider;
		this.chainRpcClientProvider = chainRpcClientProvider;
		this.remoteClientProvider = remoteClientProvider;
		this.transaction = transaction;
		this.tokenBalanceQueryService = tokenBalanceQueryService;
		this.clock = clock;
	}

	/**
	 * @param jobId  화면이 들고 있는 {@code request_id} UUID
	 * @param txHash {@code CrewToken.spend()} 트랜잭션 해시
	 * @throws BusinessException 없거나 남의 잡이면 <b>똑같이 404</b> — 403 을 주면 그 jobId 가
	 *         존재한다는 사실이 새어 나간다({@code StudioJobQueryService} 와 같은 규칙)
	 */
	public StudioSettleView settle(long userId, String jobId, String txHash) {
		UUID requestId = parse(jobId);
		StudioGenerateJob job = jobRepository.findByRequestId(requestId)
				.filter(found -> found.getUserId() == userId)
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.RESOURCE_NOT_FOUND, "생성 요청을 찾을 수 없습니다."));

		/* 같은 요청을 두 번 받아도 같은 답을 준다. 화면이 재시도하거나 사용자가 새로고침하는
		   자리라, 두 번째를 오류로 만들면 이미 끝난 일을 실패로 보여주게 된다.
		   **다른 해시로 두 번 닫는 것은 막는다** - 소각은 한 번이다 */
		if (job.getSettledAt() != null) {
			if (!job.getSettleTxHash().equalsIgnoreCase(txHash)) {
				throw new BusinessException(CommonErrorCode.CONFLICT, "이미 다른 영수증으로 정산된 생성입니다.");
			}
			return confirmed(userId);
		}

		if (job.getStatus() != StudioJobStatus.SUCCEEDED) {
			// 실패·만료된 잡은 홀드가 이미 풀려 있다. 태울 이유가 없었다
			throw new BusinessException(CommonErrorCode.CONFLICT, "정산할 수 있는 생성이 아닙니다.");
		}

		CurrentUserResult user = currentUserQueryService.findActiveUser(userId);
		if (user.walletAddress() == null || user.walletAddress().isBlank()) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "지갑이 연결돼 있지 않습니다.");
		}

		/* **아직 블록에 안 들어갔으면 PENDING 이다.** 실패가 아니라 더 기다리면 되는
		   상태라, 화면 계약(`SettleAckSchema`)도 그렇게 돼 있다. 장부는 안 닫는다 -
		   확인 못 한 소각으로 홀드를 풀면 소각 없이 무한 생성하는 길이 열린다.
		   못 닫은 홀드는 HOLD_TTL(30분) 이 지나면 스스로 풀린다 */
		if (!verifyBurn(user.walletAddress(), txHash, job.getHoldAmount())) {
			return StudioSettleView.pending(balanceOf(userId));
		}

		try {
			transaction.markSettled(requestId, userId, user.walletAddress(),
					txHash.toLowerCase(Locale.ROOT), clock.instant());
		} catch (DataIntegrityViolationException exception) {
			throw new BusinessException(CommonErrorCode.CONFLICT,
					"이미 다른 생성에 사용된 결제 영수증입니다.");
		}
		return confirmed(userId);
	}

	private StudioSettleView confirmed(long userId) {
		return StudioSettleView.confirmed(balanceOf(userId));
	}

	/** 소각 뒤 지금 쓸 수 있는 금액. 모르면 비어 있고 화면은 그걸 null 로 받는다. */
	private Long balanceOf(long userId) {
		OptionalLong available = tokenBalanceQueryService.of(userId).available();
		return available.isPresent() ? available.getAsLong() : null;
	}

	/**
	 * 영수증이 「그 사람이 그 금액을 생성 사유로 태운 것」인지 확인한다.
	 *
	 * <p><b>못 읽으면 닫지 않는다.</b> 체인이 흔들릴 때 통과시키면 그 시간 동안 소각 없이
	 * 홀드를 풀 수 있다. 홀드는 30분 뒤 어차피 만료되므로(`HOLD_TTL`) 여기서 막아도
	 * 사용자가 영구히 잠기지는 않는다.
	 */
	private boolean verifyBurn(String walletAddress, String txHash, int holdAmount) {
		BlockchainRemoteClient remote = remoteClientProvider.getIfAvailable();
		if (remote != null) {
			return remote.verifyStudioBurn(txHash, walletAddress, holdAmount);
		}
		BlockchainProperties properties = propertiesProvider.getIfAvailable();
		ChainRpcClient chainRpcClient = chainRpcClientProvider.getIfAvailable();
		if (properties == null || chainRpcClient == null) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 결제를 확인할 수 없습니다.");
		}
		String tokenAddress = properties.contracts().crewTokenAddress();
		if (tokenAddress == null || tokenAddress.isBlank()) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 결제를 확인할 수 없습니다.");
		}

		Optional<RpcTransactionReceipt> receipt = chainRpcClient.getTransactionReceipt(txHash);
		if (receipt.isEmpty()) {
			// 아직 블록에 안 들어갔다. 부르는 쪽이 PENDING 으로 답한다
			return false;
		}
		/* 영수증은 있는데 안 맞으면 **다시 불러도 안 맞는다.** 기다릴 일이 아니라
		   틀린 해시를 보낸 것이므로 오류다 */
		if (!spentEventDecoder.isStudioGenerateBurn(
				receipt.get(), tokenAddress, walletAddress, holdAmount)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "결제 영수증을 확인하지 못했습니다.");
		}
		return true;
	}

	private static UUID parse(String jobId) {
		try {
			return UUID.fromString(jobId);
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND, "생성 요청을 찾을 수 없습니다.");
		}
	}
}
