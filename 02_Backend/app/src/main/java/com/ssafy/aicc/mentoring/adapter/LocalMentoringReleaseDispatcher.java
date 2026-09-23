package com.ssafy.aicc.mentoring.adapter;

import java.math.BigInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.client.ChainListenerClient;
import com.ssafy.aicc.blockchain.client.MentoringReleaseRequest;
import com.ssafy.aicc.mentoring.service.MentoringReleaseDispatcher;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled",
		havingValue = "false", matchIfMissing = true)
class LocalMentoringReleaseDispatcher implements MentoringReleaseDispatcher {
	private static final Logger log = LoggerFactory.getLogger(LocalMentoringReleaseDispatcher.class);
	private final ObjectProvider<ChainListenerClient> listenerProvider;

	LocalMentoringReleaseDispatcher(ObjectProvider<ChainListenerClient> listenerProvider) {
		this.listenerProvider = listenerProvider;
	}

	@Override
	public String release(long threadId, BigInteger escrowRequestId) {
		ChainListenerClient listener = listenerProvider.getIfAvailable();
		if (listener == null || escrowRequestId == null) {
			log.warn("멘토링 {} 지급을 건너뛴다 — 리스너 없음 또는 예치 번호 없음", threadId);
			return null;
		}
		try {
			return listener.releaseMentoring(new MentoringReleaseRequest(
					escrowRequestId.longValueExact())).txHash();
		} catch (RuntimeException exception) {
			log.error("멘토링 {} 지급 실패. 답변은 남긴다", threadId, exception);
			return null;
		}
	}
}
