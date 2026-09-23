package com.ssafy.aicc.mentoring.service;

import java.time.Clock;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.client.ChainListenerClient;
import com.ssafy.aicc.blockchain.client.MentoringRefundRequest;
import com.ssafy.aicc.blockchain.client.MentoringReleaseRequest;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.repository.MentoringThreadRepository;

/**
 * 로컬 listener 모드에서 <b>돈이 제자리를 못 찾은 건</b>을 주기적으로 밀어준다.
 * 원격 MSA 모드는 별도 지급·반환 reconciler가 처리한다.
 *
 * <p>두 가지를 본다.
 *
 * <pre>
 *   기한 지난 예치     72시간이 지났는데 아직 PENDING   → refund() 로 멘티에게 반환
 *   지급 못 한 답변     ANSWERED 인데 영수증이 없음      → release() 다시 시도
 * </pre>
 *
 * <p><b>둘 다 없으면 돈이 잠긴 채로 남는다.</b> 앞쪽은 멘티가 알아채고 직접 눌러야 하고,
 * 뒤쪽은 멘토가 일을 했는데 돈을 못 받는다. 어느 쪽도 사용자가 해결할 일이 아니다.
 *
 * <p><b>때가 안 됐으면 컨트랙트가 막는다.</b> {@code refund} 는 permissionless 지만 마감
 * 경과를 {@code DeadlineNotExpired} 로 걸어 둔다. 그래서 릴레이어가 눌러도 안전하다 —
 * 우리가 할 수 있는 일은 「때가 된 것을 대신 눌러주는 것」뿐이다.
 *
 * <p>스케줄 등록은 {@code MentoringSchedulingConfiguration} 이 한다. 테스트에서 저절로 돌면
 * 남의 행을 건드린다({@code StudioJobReaper} 와 같은 이유).
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled",
		havingValue = "false", matchIfMissing = true)
public class MentoringReaper {

	private static final Logger log = LoggerFactory.getLogger(MentoringReaper.class);

	/** 한 번에 다 집으면 외부 호출이 길어진다. 남으면 다음 주기가 가져간다. */
	private static final Limit BATCH = Limit.of(50);

	private final MentoringThreadRepository threadRepository;
	private final ObjectProvider<ChainListenerClient> listenerProvider;
	private final MentoringRefundTransaction refunds;
	private final MentoringSettlementTransaction settlements;
	private final Clock clock;

	public MentoringReaper(
			MentoringThreadRepository threadRepository,
			ObjectProvider<ChainListenerClient> listenerProvider,
			MentoringRefundTransaction refunds,
			MentoringSettlementTransaction settlements,
			Clock clock
	) {
		this.threadRepository = threadRepository;
		this.listenerProvider = listenerProvider;
		this.refunds = refunds;
		this.settlements = settlements;
		this.clock = clock;
	}

	/** @return 이번에 민 건수 */
	public int reap() {
		ChainListenerClient listener = listenerProvider.getIfAvailable();
		if (listener == null) {
			return 0;
		}
		return refundExpired(listener) + retryUnpaidAnswers(listener);
	}

	/**
	 * 기한이 지난 예치를 돌려준다.
	 *
	 * <p><b>체인이 받아준 것만 EXPIRED 로 적는다.</b> 먼저 적고 나중에 밀면, 밀기가 실패했을 때
	 * 화면은 「돌려받았다」는데 돈은 잠겨 있는 상태가 된다. 다음 주기가 다시 집도록 둔다.
	 */
	private int refundExpired(ChainListenerClient listener) {
		List<MentoringThread> expired = threadRepository.findExpired(clock.instant(), BATCH);
		int done = 0;
		for (MentoringThread thread : expired) {
			if (thread.getEscrowRequestId() == null) {
				continue;
			}
			try {
				if (!refunds.eligible(thread.getId(), thread.getEscrowRequestId())) continue;
				String txHash = listener.refundMentoring(
						new MentoringRefundRequest(thread.getEscrowRequestId().longValueExact())).txHash();
				if (txHash == null || txHash.isBlank()) {
					log.warn("멘토링 {} 반환 해시가 비어 있어 기록하지 않습니다", thread.getId());
					continue;
				}
				if (refunds.record(thread.getId(), thread.getEscrowRequestId(), txHash)) {
					done++;
				} else {
					log.warn("멘토링 {} 반환 제출 뒤 상태가 바뀌어 해시를 기록하지 못했습니다", thread.getId());
				}
			} catch (RuntimeException exception) {
				log.warn("멘토링 {} 반환 실패. 다음 주기에 다시 민다", thread.getId(), exception);
			}
		}
		if (done > 0) {
			log.info("기한이 지난 멘토링 {}건을 반환했습니다", done);
		}
		return done;
	}

	/**
	 * 답변은 됐는데 지급이 안 나간 건을 다시 민다.
	 *
	 * <p>답변 시점에 릴레이어가 흔들리면 글은 남기고 돈은 못 보낸 채로 끝난다
	 * ({@code MentoringThreadService#answer}). 그 건을 여기서 줍는다.
	 */
	private int retryUnpaidAnswers(ChainListenerClient listener) {
		List<MentoringThread> unpaid = threadRepository.findAnsweredWithoutSettlement(BATCH);
		int done = 0;
		for (MentoringThread thread : unpaid) {
			if (thread.getEscrowRequestId() == null) {
				continue;
			}
			try {
				if (!settlements.eligible(thread.getId(), thread.getEscrowRequestId())) continue;
				String txHash = listener.releaseMentoring(
						new MentoringReleaseRequest(thread.getEscrowRequestId().longValueExact())).txHash();
				if (txHash == null || txHash.isBlank()) {
					log.warn("멘토링 {} 지급 해시가 비어 있어 기록하지 않습니다", thread.getId());
					continue;
				}
				if (settlements.record(thread.getId(), thread.getEscrowRequestId(), txHash)) {
					done++;
				} else {
					log.warn("멘토링 {} 지급 제출 뒤 상태가 바뀌어 해시를 기록하지 못했습니다", thread.getId());
				}
			} catch (RuntimeException exception) {
				log.warn("멘토링 {} 지급 재시도 실패", thread.getId(), exception);
			}
		}
		if (done > 0) {
			log.info("지급이 밀려 있던 멘토링 {}건을 보냈습니다", done);
		}
		return done;
	}
}
