package com.ssafy.aicc.mentoring.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient.RequestSnapshot;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.repository.MentoringThreadRepository;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = {"remote.enabled", "mentoring-release.enabled"},
		havingValue = "true")
class RemoteMentoringReleaseReconciler {
	private static final Logger log = LoggerFactory.getLogger(RemoteMentoringReleaseReconciler.class);

	private final MentoringThreadRepository threads;
	private final BlockchainRemoteClient blockchain;
	private final RemoteMentoringSettlementTransaction settlements;
	private final int batchSize;
	private long cursor;

	RemoteMentoringReleaseReconciler(
			MentoringThreadRepository threads,
			BlockchainRemoteClient blockchain,
			RemoteMentoringSettlementTransaction settlements,
			@Value("${aicc.blockchain.mentoring-release.reconciliation-batch-size:20}") int batchSize
	) {
		if (batchSize <= 0) throw new IllegalArgumentException("mentoring release batch size must be positive");
		this.threads = threads;
		this.blockchain = blockchain;
		this.settlements = settlements;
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
				} else if ("UNKNOWN".equals(result.status()) || "REJECTED".equals(result.status())
						|| "VOIDED".equals(result.status())) {
					log.warn("멘토링 지급 확인 필요. threadId={}, requestId={}, status={}",
							thread.getId(), result.requestId(), result.status());
				}
			} catch (RuntimeException exception) {
				log.error("멘토링 지급 재검사 실패. threadId={}", thread.getId(), exception);
			}
		}
	}
}
