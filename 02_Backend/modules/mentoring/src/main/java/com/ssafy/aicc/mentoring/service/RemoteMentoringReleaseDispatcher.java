package com.ssafy.aicc.mentoring.service;

import java.math.BigInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteMentoringReleaseDispatcher implements MentoringReleaseDispatcher {
	private static final Logger log = LoggerFactory.getLogger(RemoteMentoringReleaseDispatcher.class);
	private final ApplicationEventPublisher events;

	RemoteMentoringReleaseDispatcher(ApplicationEventPublisher events) {
		this.events = events;
	}

	@Override
	public String release(long threadId, BigInteger escrowRequestId) {
		if (escrowRequestId == null) {
			log.warn("멘토링 {} 지급 의도를 보낼 예치 번호가 없습니다", threadId);
			return null;
		}
		events.publishEvent(new MentoringAnsweredEvent(threadId, escrowRequestId));
		return null;
	}
}
