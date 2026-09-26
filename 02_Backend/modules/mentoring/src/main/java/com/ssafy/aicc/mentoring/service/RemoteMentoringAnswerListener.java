package com.ssafy.aicc.mentoring.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.ssafy.aicc.mentoring.adapter.MentoringBlockchainClient;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = {"remote.enabled", "mentoring-release.enabled"},
		havingValue = "true")
class RemoteMentoringAnswerListener {
	private static final Logger log = LoggerFactory.getLogger(RemoteMentoringAnswerListener.class);
	private final MentoringBlockchainClient blockchain;

	RemoteMentoringAnswerListener(MentoringBlockchainClient blockchain) {
		this.blockchain = blockchain;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onAnswered(MentoringAnsweredEvent event) {
		try {
			blockchain.releaseMentoring(event.threadId(), event.escrowRequestId().longValueExact());
		} catch (RuntimeException exception) {
			// The reconciliation scan retries this deterministic intent outside the answer transaction.
			log.error("멘토링 지급 의도 전달 실패. threadId={}", event.threadId(), exception);
		}
	}
}
