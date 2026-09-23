package com.ssafy.aicc.mentoring.service;

import java.math.BigInteger;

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
}
