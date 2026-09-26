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
@ConditionalOnProperty(prefix = "aicc.blockchain", name = {"remote.enabled", "mentoring-release.enabled"},
		havingValue = "true")
public class RemoteMentoringReleaseReconciler {
	private static final Logger log = LoggerFactory.getLogger(RemoteMentoringReleaseReconciler.class);

	private final MentoringThreadRepository threads;
	private final MentoringBlockchainClient blockchain;
	private final MentoringSettlementTransaction settlements;
	private final Clock clock;
	private final int batchSize;
	private long cursor;

	RemoteMentoringReleaseReconciler(
			MentoringThreadRepository threads,
			MentoringBlockchainClient blockchain,
			MentoringSettlementTransaction settlements,
			Clock clock,
			@Value("${aicc.blockchain.mentoring-release.reconciliation-batch-size:20}") int batchSize
	) {
		if (batchSize <= 0) throw new IllegalArgumentException("mentoring release batch size must be positive");
		this.threads = threads;
		this.blockchain = blockchain;
		this.settlements = settlements;
		this.clock = clock;
		this.batchSize = batchSize;
	}

	@Scheduled(fixedDelayString = "${aicc.blockchain.mentoring-release.reconciliation-delay:1m}",
			initialDelayString = "${aicc.blockchain.mentoring-release.reconciliation-delay:1m}")
	public void reconcile() {
		List<MentoringThread> batch = threads.findAnsweredWithoutSettlementAfterId(cursor, Limit.of(batchSize));
		if (batch.isEmpty()) {
			cursor = 0;
			return;
		}
		for (MentoringThread thread : batch) {
			cursor = thread.getId();
			try {
				RequestSnapshot result = blockchain.releaseMentoring(
						thread.getId(), thread.getEscrowRequestId().longValueExact());
				if ("CONFIRMED".equals(result.status())) {
					if (result.txHash() == null || result.txHash().isBlank()) {
						throw new IllegalStateException("confirmed mentoring release has no txHash");
					}
					settlements.record(thread.getId(), thread.getEscrowRequestId(), result.txHash());
				} else if ("REJECTED".equals(result.status()) || "VOIDED".equals(result.status())) {
					// 다시 보내도 같은 답이다. 적고 재검사에서 뺀다(V32). 운영자가 원인을 본다
					settlements.recordFailure(thread.getId(), thread.getEscrowRequestId(), result.status(),
							clock.instant());
					log.error("MENTORING_RELEASE_FAILED 멘토링 지급이 체인에서 끝났다. threadId={}, requestId={}, status={}",
							thread.getId(), result.requestId(), result.status());
				} else if ("UNKNOWN".equals(result.status())) {
					log.warn("멘토링 지급 확인 필요. threadId={}, requestId={}, status={}",
							thread.getId(), result.requestId(), result.status());
				}
			} catch (RuntimeException exception) {
				log.error("멘토링 지급 재검사 실패. threadId={}", thread.getId(), exception);
			}
		}
	}
}
