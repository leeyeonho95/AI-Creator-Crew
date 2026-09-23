package com.ssafy.aicc.mentoring.service;

import java.math.BigInteger;
import java.time.Clock;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.mentoring.domain.MentoringStatus;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.repository.MentoringThreadRepository;

@Component
class RemoteMentoringRefundTransaction {
	private final MentoringThreadRepository threads;
	private final Clock clock;

	RemoteMentoringRefundTransaction(MentoringThreadRepository threads, Clock clock) {
		this.threads = threads;
		this.clock = clock;
	}

	@Transactional
	boolean eligible(long threadId, BigInteger escrowRequestId) {
		MentoringThread thread = threads.lockById(threadId).orElse(null);
		return matches(thread, escrowRequestId);
	}

	@Transactional
	boolean record(long threadId, BigInteger escrowRequestId, String txHash) {
		MentoringThread thread = threads.lockById(threadId).orElse(null);
		if (!matches(thread, escrowRequestId)) return false;
		thread.expire(txHash);
		return true;
	}

	private boolean matches(MentoringThread thread, BigInteger escrowRequestId) {
		return thread != null && escrowRequestId.equals(thread.getEscrowRequestId())
				&& (thread.getStatus() == MentoringStatus.PENDING
						|| thread.getStatus() == MentoringStatus.ACCEPTED)
				&& !clock.instant().isBefore(thread.getExpiresAt());
	}
}
