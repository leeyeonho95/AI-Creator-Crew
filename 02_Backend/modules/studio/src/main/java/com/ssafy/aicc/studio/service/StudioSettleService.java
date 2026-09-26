package com.ssafy.aicc.studio.service;

import java.time.Clock;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.dao.DataIntegrityViolationException;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.studio.application.StudioWalletLookup;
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
 * Blockchain 요청 기록에 행이 없다. 해시만 받고 닫아주면 아무 해시나 보내
 * 홀드를 공짜로 풀 수 있다 — 소각 없이 무한히 생성하는 길이 된다. 로컬 모드에서는
 * 영수증을 직접 읽고, 원격 모드에서는 Blockchain Service가 「누가·얼마를·무슨 사유로」를
 * 확인한다.
 *
 * <p>잡은 Studio, 영수증은 Blockchain Service, 지갑 주소는 Identity 소유다. 앞의 둘은 {@link StudioBurnVerifier},
 * 지갑은 {@link StudioWalletLookup} 포트로 묻는다(MSA 5단계). 원격을 기다리는 동안 트랜잭션을 열지 않는다 — 장부를
 * 닫는 짧은 트랜잭션({@link StudioSettleTransaction})은 원격 확인이 다 끝난 뒤에 연다.
 */
@Service
public class StudioSettleService {

	private final StudioGenerateJobRepository jobRepository;
	private final StudioWalletLookup wallets;
	private final StudioBurnVerifier burnVerifier;
	private final StudioSettleTransaction transaction;
	private final TokenBalanceQueryService tokenBalanceQueryService;
	private final Clock clock;

	public StudioSettleService(
			StudioGenerateJobRepository jobRepository,
			StudioWalletLookup wallets,
			StudioBurnVerifier burnVerifier,
			StudioSettleTransaction transaction,
			TokenBalanceQueryService tokenBalanceQueryService,
			Clock clock
	) {
		this.jobRepository = jobRepository;
		this.wallets = wallets;
		this.burnVerifier = burnVerifier;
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

		String wallet = wallets.activeWallet(userId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.CONFLICT, "지갑이 연결돼 있지 않습니다."));

		/* **아직 블록에 안 들어갔으면 PENDING 이다.** 실패가 아니라 더 기다리면 되는
		   상태라, 화면 계약(`SettleAckSchema`)도 그렇게 돼 있다. 장부는 안 닫는다 -
		   확인 못 한 소각으로 홀드를 풀면 소각 없이 무한 생성하는 길이 열린다.
		   못 닫은 홀드는 HOLD_TTL(30분) 이 지나면 스스로 풀린다 */
		if (!burnVerifier.verify(wallet, txHash, job.getHoldAmount())) {
			return StudioSettleView.pending(balanceOf(userId));
		}

		/* 확인하는 사이에 지갑을 바꿨으면 닫지 않는다. 확인한 영수증은 옛 지갑의 소각이다. 전에는 장부를 잠근
		   트랜잭션 안에서 다시 읽었는데, 지갑은 이제 원격(Identity)이라 트랜잭션 밖에서 다시 묻는다 */
		if (!wallets.activeWallet(userId).map(wallet::equalsIgnoreCase).orElse(false)) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "정산할 수 있는 생성이 아닙니다.");
		}

		try {
			transaction.markSettled(requestId, userId, txHash.toLowerCase(Locale.ROOT), clock.instant());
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

	/** 잘못된 생성 요청 번호는 존재 여부를 숨기기 위해 404로 처리한다. */
	private static UUID parse(String jobId) {
		try {
			return UUID.fromString(jobId);
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND, "생성 요청을 찾을 수 없습니다.");
		}
	}
}
