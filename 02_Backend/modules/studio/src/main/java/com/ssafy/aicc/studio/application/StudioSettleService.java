package com.ssafy.aicc.studio.application;

import java.time.Clock;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.studio.domain.StudioJobStatus;
import com.ssafy.aicc.studio.repository.StudioGenerateJobRepository;

/**
 * 생성 정산 — `POST /api/studio/jobs/{jobId}/settle`(설계 문서 9절 8단계).
 *
 * <p><b>여기가 토큰이 실제로 줄어드는 지점이다.</b> 그 전까지 생성은 홀드만 잡고 있고,
 * 홀드는 30분이 지나면 리퍼가 푼다 — 정산이 없으면 생성이 사실상 공짜다.
 *
 * <p>서버가 스스로 태울 수 없다(규칙 2). 사용자가 서명하고 화면이 해시를 보고한다.
 * {@code event Spent(address from, uint256 amount, bytes32 reason)} 에 요청 식별자가 없어
 * <b>체인만 봐서는 어느 생성 건인지 알 수 없기 때문</b>이다.
 *
 * <p>같은 해시를 두 번 쓰지 못하게 하는 것이 이 클래스의 핵심이다. 막는 것은 애플리케이션이
 * 아니라 {@code uk_studio_generate_jobs_settle_tx} 유니크 인덱스다 — 두 탭에서 동시에
 * 누르면 둘 다 「없음」을 보고 통과하므로 마지막 방어선은 DB 여야 한다.
 */
@Service
public class StudioSettleService {

	private static final Logger log = LoggerFactory.getLogger(StudioSettleService.class);

	/** 0x + 64 자리. 마이그레이션의 {@code ck_studio_generate_jobs_settle_tx_hash} 와 같은 규칙이다. */
	private static final Pattern TX_HASH = Pattern.compile("^0x[0-9a-f]{64}$");

	private final StudioGenerateJobRepository jobRepository;
	private final TokenSpendPort spends;
	private final TokenBalancePort balances;
	private final Clock clock;

	public StudioSettleService(
			StudioGenerateJobRepository jobRepository,
			TokenSpendPort spends,
			TokenBalancePort balances,
			Clock clock
	) {
		this.jobRepository = jobRepository;
		this.spends = spends;
		this.balances = balances;
		this.clock = clock;
	}

	@Transactional
	public StudioSettleResult settle(long userId, UUID requestId, String rawTxHash) {
		String txHash = normalize(rawTxHash);

		// 잠근다. 같은 잡에 두 번 보고하면 나중 것이 앞의 판단을 못 보고 지나간다.
		StudioGenerateJob job = jobRepository.lockByRequestId(requestId)
				.filter(found -> found.getUserId() == userId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

		// **멱등하다.** 화면이 재시도해도, PENDING 을 받고 다시 물어도 같은 답이 나와야 한다.
		if (job.getSettledAt() != null) {
			if (!txHash.equals(job.getSettleTxHash())) {
				// 이미 다른 해시로 확정됐다. 두 번 받을 수 없다.
				throw new BusinessException(CommonErrorCode.CONFLICT, "이미 정산된 생성입니다.");
			}
			return new StudioSettleResult(true, availableBalance(userId));
		}

		// 성공한 생성만 소비한다. 실패·만료는 홀드가 이미 풀렸고 받을 것이 없다.
		if (job.getStatus() != StudioJobStatus.SUCCEEDED) {
			throw new BusinessException(
					CommonErrorCode.CONFLICT, "정산할 수 있는 상태가 아닙니다.");
		}

		if (job.getSettleTxHash() != null && !job.getSettleTxHash().equals(txHash)) {
			// 앞서 다른 해시를 보고해 두고 또 다른 것을 들고 왔다. 무엇이 맞는지 알 수 없다.
			throw new BusinessException(CommonErrorCode.CONFLICT, "이미 다른 트랜잭션이 보고되었습니다.");
		}

		claim(job, txHash);

		TokenSpendPort.Verdict verdict = spends.verify(userId, txHash, job.getHoldAmount());
		switch (verdict) {
			case CONFIRMED -> {
				job.confirmSettlement(clock.instant());
				log.info("생성 정산 확정 jobId={} tx={} hold={}",
						requestId, txHash, job.getHoldAmount());
				return new StudioSettleResult(true, availableBalance(userId));
			}
			case PENDING -> {
				// 해시는 잡아 둔 채로 커밋한다. 확정은 StudioSettleConfirmer 가 마무리한다.
				log.info("생성 정산 대기 jobId={} tx={}", requestId, txHash);
				return new StudioSettleResult(false, availableBalance(userId));
			}
			default -> {
				// 던지면 트랜잭션이 되돌아가 claim 도 함께 풀린다 — 잡아 둔 해시가 남지 않는다.
				log.warn("생성 정산 거절 jobId={} tx={}", requestId, txHash);
				throw new BusinessException(
						CommonErrorCode.VALIDATION_FAILED, "소각 트랜잭션을 확인하지 못했습니다.");
			}
		}
	}

	/**
	 * 해시를 이 잡의 것으로 잡는다.
	 *
	 * <p>영수증을 보기 <b>전에</b> 적는다. 확정될 때까지 비워 두면 같은 해시를 다른 잡에도
	 * 보고해 둘 다 통과시킬 수 있다 — 유니크 인덱스는 값이 들어가야 일한다.
	 */
	private void claim(StudioGenerateJob job, String txHash) {
		if (txHash.equals(job.getSettleTxHash())) {
			return; // 이미 잡아 뒀다. PENDING 을 받고 다시 온 경우다.
		}
		job.claimSettlement(txHash);
		try {
			jobRepository.flush();
		} catch (DataIntegrityViolationException exception) {
			// 다른 잡이 이 해시를 이미 가져갔다. 한 번 태운 토큰으로 두 건을 정산하려는 것이다.
			log.warn("이미 쓰인 소각 트랜잭션 tx={}", txHash);
			throw new BusinessException(
					CommonErrorCode.CONFLICT, "이미 다른 생성에 사용된 트랜잭션입니다.");
		}
	}

	/**
	 * 소비 뒤 가용 잔액. <b>모르면 null 이다.</b>
	 *
	 * <p>0 으로 뭉개면 화면이 「잔액 0」을 띄워 사용자가 없는 문제를 본다. 체인이 꺼진
	 * 로컬에서도 화면이 돌아야 한다.
	 */
	private Long availableBalance(long userId) {
		OptionalLong balance = balances.balanceOf(userId);
		if (balance.isEmpty()) {
			return null;
		}
		long held = jobRepository.sumActiveHolds(
				userId, clock.instant().minus(StudioGenerateTransaction.HOLD_TTL));
		return Math.max(0, balance.getAsLong() - held);
	}

	/**
	 * 해시를 소문자로 내린다.
	 *
	 * <p><b>대소문자만 바꿔 보내면 유니크 인덱스를 피해 두 번 정산된다.</b> 체인은 같은
	 * 트랜잭션인데 문자열은 다르기 때문이다. DB 에도 같은 검사를 걸어 뒀다.
	 */
	private static String normalize(String rawTxHash) {
		String txHash = rawTxHash == null ? "" : rawTxHash.trim().toLowerCase(java.util.Locale.ROOT);
		if (!TX_HASH.matcher(txHash).matches()) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "트랜잭션 해시 형식이 올바르지 않습니다.");
		}
		return txHash;
	}
}
