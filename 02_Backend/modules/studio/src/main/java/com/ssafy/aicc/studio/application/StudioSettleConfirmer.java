package com.ssafy.aicc.studio.application;

import java.time.Clock;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.studio.repository.StudioGenerateJobRepository;

/**
 * {@code PENDING} 으로 남은 정산을 마무리한다.
 *
 * <p>화면은 소각 해시를 보고하고 <b>낙관적으로 넘어간다.</b> 그 순간 영수증이 아직 없으면
 * 서버는 해시만 잡아 두고 {@code PENDING} 을 준다. 그 뒤로 다시 물어볼 사람이 없으므로
 * 여기서 마무리하지 않으면 그 잡은 영원히 미확정으로 남는다 — 사용자는 토큰을 태웠는데
 * 홀드는 리퍼가 30분 뒤에 풀어 주는, <b>두 번 내는 모양</b>이 된다.
 *
 * <p>거절된 것은 해시를 놓아 준다. 사용자가 다시 서명해 보고할 수 있어야 한다.
 */
@Component
public class StudioSettleConfirmer {

	private static final Logger log = LoggerFactory.getLogger(StudioSettleConfirmer.class);

	/** 한 번에 다 집으면 RPC 를 그만큼 두드린다. 남으면 다음 주기가 가져간다. */
	private static final Limit BATCH = Limit.of(50);

	private final StudioGenerateJobRepository jobRepository;
	private final TokenSpendPort spends;
	private final Clock clock;

	public StudioSettleConfirmer(
			StudioGenerateJobRepository jobRepository, TokenSpendPort spends, Clock clock) {
		this.jobRepository = jobRepository;
		this.spends = spends;
		this.clock = clock;
	}

	/** @return 이번에 확정한 건수 */
	@Transactional
	public int confirm() {
		List<StudioGenerateJob> pending = jobRepository.findPendingSettlements(BATCH);
		int confirmed = 0;
		for (StudioGenerateJob job : pending) {
			TokenSpendPort.Verdict verdict =
					spends.verify(job.getUserId(), job.getSettleTxHash(), job.getHoldAmount());
			switch (verdict) {
				case CONFIRMED -> {
					job.confirmSettlement(clock.instant());
					confirmed++;
				}
				case REJECTED -> {
					// 영수증이 실패였거나 내용이 안 맞았다. 해시를 놓아 사용자가 다시
					// 보고할 수 있게 한다 — 잡아 둔 채로 두면 그 잡은 영영 정산이 막힌다.
					log.warn("정산 거절 — 해시를 놓습니다 jobId={} tx={}",
							job.getRequestId(), job.getSettleTxHash());
					job.releaseSettlementClaim();
				}
				// PENDING 이면 그대로 둔다. 다음 주기가 다시 본다.
				default -> { }
			}
		}
		if (confirmed > 0) {
			log.info("생성 정산 {}건을 확정했습니다", confirmed);
		}
		return confirmed;
	}
}
