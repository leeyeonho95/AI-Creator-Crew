package com.ssafy.aicc.mentoring.service;

import java.math.BigInteger;
import java.time.Clock;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.mentoring.domain.MentoringStatus;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.repository.MentoringThreadRepository;

@Component
class MentoringRefundTransaction {
	private final MentoringThreadRepository threads;
	private final Clock clock;

	MentoringRefundTransaction(MentoringThreadRepository threads, Clock clock) {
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

	/** 기한 반환이 체인에서 되돌릴 수 없게 끝났다 */
	@Transactional
	boolean recordFailure(long threadId, BigInteger escrowRequestId, String failureStatus) {
		MentoringThread thread = threads.lockById(threadId).orElse(null);
		if (!matches(thread, escrowRequestId)) return false;
		thread.recordChainFailure(failureStatus, clock.instant());
		return true;
	}

	private boolean matches(MentoringThread thread, BigInteger escrowRequestId) {
		return thread != null && escrowRequestId.equals(thread.getEscrowRequestId())
				&& (thread.getStatus() == MentoringStatus.PENDING
						|| thread.getStatus() == MentoringStatus.ACCEPTED)
				&& !clock.instant().isBefore(thread.getExpiresAt());
	}
}
