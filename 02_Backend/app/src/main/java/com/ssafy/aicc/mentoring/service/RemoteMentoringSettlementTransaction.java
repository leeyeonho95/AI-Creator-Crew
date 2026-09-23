package com.ssafy.aicc.mentoring.service;

import java.math.BigInteger;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.mentoring.domain.MentoringStatus;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.repository.MentoringThreadRepository;

@Component
class RemoteMentoringSettlementTransaction {
	private final MentoringThreadRepository threads;

	RemoteMentoringSettlementTransaction(MentoringThreadRepository threads) {
		this.threads = threads;
	}

	@Transactional
	boolean record(long threadId, BigInteger escrowRequestId, String txHash) {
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
