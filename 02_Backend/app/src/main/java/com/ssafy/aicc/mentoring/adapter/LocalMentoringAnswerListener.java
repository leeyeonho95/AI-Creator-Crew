package com.ssafy.aicc.mentoring.adapter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.ssafy.aicc.blockchain.client.ChainListenerClient;
import com.ssafy.aicc.blockchain.client.MentoringReleaseRequest;
import com.ssafy.aicc.mentoring.service.MentoringAnsweredEvent;
import com.ssafy.aicc.mentoring.service.MentoringSettlementTransaction;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled",
		havingValue = "false", matchIfMissing = true)
class LocalMentoringAnswerListener {
	private static final Logger log = LoggerFactory.getLogger(LocalMentoringAnswerListener.class);
	private final ObjectProvider<ChainListenerClient> listenerProvider;
	private final MentoringSettlementTransaction settlements;

	LocalMentoringAnswerListener(ObjectProvider<ChainListenerClient> listenerProvider,
			MentoringSettlementTransaction settlements) {
		this.listenerProvider = listenerProvider;
		this.settlements = settlements;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onAnswered(MentoringAnsweredEvent event) {
		ChainListenerClient listener = listenerProvider.getIfAvailable();
		if (listener == null) {
			log.warn("멘토링 {} 지급을 건너뛴다 — 리스너 없음", event.threadId());
			return;
		}
		try {
			String txHash = listener.releaseMentoring(new MentoringReleaseRequest(
					event.escrowRequestId().longValueExact())).txHash();
			if (txHash == null || txHash.isBlank()
					|| !settlements.record(event.threadId(), event.escrowRequestId(), txHash)) {
				log.warn("멘토링 {} 지급 해시 기록 실패. 재검사가 필요합니다", event.threadId());
			}
		} catch (RuntimeException exception) {
			log.error("멘토링 {} 지급 실패. 답변은 남기고 리퍼가 재시도합니다", event.threadId(), exception);
		}
	}
}
