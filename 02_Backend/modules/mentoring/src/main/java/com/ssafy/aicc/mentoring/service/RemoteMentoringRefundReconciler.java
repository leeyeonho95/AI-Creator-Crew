package com.ssafy.aicc.mentoring.service;

import java.time.Clock;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.mentoring.adapter.MentoringBlockchainClient;
import com.ssafy.aicc.mentoring.adapter.MentoringBlockchainClient.RequestSnapshot;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.repository.MentoringThreadRepository;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = {"remote.enabled", "mentoring-refund.enabled"},
		havingValue = "true")
public class RemoteMentoringRefundReconciler {
	private static final Logger log = LoggerFactory.getLogger(RemoteMentoringRefundReconciler.class);
	private final MentoringThreadRepository threads;
	private final MentoringBlockchainClient blockchain;
	private final MentoringRefundTransaction refunds;
	private final Clock clock;
	private final int batchSize;
	private long cursor;

	RemoteMentoringRefundReconciler(
			MentoringThreadRepository threads,
			MentoringBlockchainClient blockchain,
			MentoringRefundTransaction refunds,
			Clock clock,
			@Value("${aicc.blockchain.mentoring-refund.reconciliation-batch-size:20}") int batchSize
	) {
		if (batchSize <= 0) throw new IllegalArgumentException("mentoring refund batch size must be positive");
		this.threads = threads;
		this.blockchain = blockchain;
		this.refunds = refunds;
		this.clock = clock;
		this.batchSize = batchSize;
	}

	@Scheduled(fixedDelayString = "${aicc.blockchain.mentoring-refund.reconciliation-delay:1m}",
			initialDelayString = "${aicc.blockchain.mentoring-refund.reconciliation-delay:1m}")
	public void reconcile() {
		List<MentoringThread> batch = threads.findRefundCandidatesAfterId(
				cursor, clock.instant(), Limit.of(batchSize));
		if (batch.isEmpty()) {
			cursor = 0;
			return;
		}
		for (MentoringThread thread : batch) {
			cursor = thread.getId();
			try {
				if (!refunds.eligible(thread.getId(), thread.getEscrowRequestId())) continue;
				RequestSnapshot result = blockchain.refundMentoring(
						thread.getId(), thread.getEscrowRequestId().longValueExact());
				if ("CONFIRMED".equals(result.status())) {
					if (result.txHash() == null || result.txHash().isBlank()) {
						throw new IllegalStateException("confirmed mentoring refund has no txHash");
					}
					refunds.record(thread.getId(), thread.getEscrowRequestId(), result.txHash());
				} else if ("REJECTED".equals(result.status()) || "VOIDED".equals(result.status())) {
					refunds.recordFailure(thread.getId(), thread.getEscrowRequestId(), result.status());
					log.error("MENTORING_REFUND_FAILED 멘토링 기한 반환이 체인에서 끝났다. threadId={}, requestId={}, status={}",
							thread.getId(), result.requestId(), result.status());
				} else if ("UNKNOWN".equals(result.status())) {
					log.warn("멘토링 반환 확인 필요. threadId={}, requestId={}, status={}",
							thread.getId(), result.requestId(), result.status());
				}
			} catch (RuntimeException exception) {
				log.error("멘토링 반환 재검사 실패. threadId={}", thread.getId(), exception);
			}
		}
	}
}
