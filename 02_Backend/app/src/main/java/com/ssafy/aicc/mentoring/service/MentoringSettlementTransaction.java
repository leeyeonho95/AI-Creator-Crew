package com.ssafy.aicc.mentoring.service;

import java.math.BigInteger;
import java.time.Instant;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.mentoring.domain.MentoringStatus;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.repository.MentoringThreadRepository;

@Component
public class MentoringSettlementTransaction {
	private final MentoringThreadRepository threads;

	MentoringSettlementTransaction(MentoringThreadRepository threads) {
		this.threads = threads;
	}

	@Transactional
	public boolean eligible(long threadId, BigInteger escrowRequestId) {
		MentoringThread thread = threads.lockById(threadId).orElse(null);
		return thread != null && thread.getStatus() == MentoringStatus.ANSWERED
				&& escrowRequestId.equals(thread.getEscrowRequestId())
				&& thread.getSettleTxHash() == null;
	}

	// AFTER_COMMIT listener must write in a new transaction, not reuse the completed answer transaction.
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public boolean record(long threadId, BigInteger escrowRequestId, String txHash) {
		MentoringThread thread = threads.lockById(threadId).orElse(null);
		if (thread == null || thread.getStatus() != MentoringStatus.ANSWERED
				|| !escrowRequestId.equals(thread.getEscrowRequestId())) {
			return false;
		}
		if (thread.getSettleTxHash() != null) {
			return thread.getSettleTxHash().equalsIgnoreCase(txHash);
		}
		thread.recordSettlement(txHash);
		return true;
	}

	/** 지급이 체인에서 되돌릴 수 없게 끝났다. 아직 답변됨·미지급인 그 스레드에만 적는다 */
	@Transactional
	public boolean recordFailure(long threadId, BigInteger escrowRequestId, String failureStatus, Instant now) {
		MentoringThread thread = threads.lockById(threadId).orElse(null);
		if (thread == null || thread.getStatus() != MentoringStatus.ANSWERED
				|| !escrowRequestId.equals(thread.getEscrowRequestId()) || thread.getSettleTxHash() != null) {
			return false;
		}
		thread.recordChainFailure(failureStatus, now);
		return true;
	}
}
