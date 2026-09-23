package com.ssafy.aicc.mentoring.service;

import java.math.BigInteger;
import java.time.Instant;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.repository.MentoringThreadRepository;

@Component
class MentoringAskTransaction {
	private final MentoringThreadRepository threads;
	private final CurrentUserQueryService users;

	MentoringAskTransaction(MentoringThreadRepository threads, CurrentUserQueryService users) {
		this.threads = threads;
		this.users = users;
	}

	@Transactional
	MentoringThread create(
			long askerId, long mentorId, String askerWallet, String mentorWallet,
			Long artworkId, String question, String txHash,
			BigInteger requestId, int styleId, int price, Instant now
	) {
		MentoringThread existing = threads.findByEscrowRequestId(requestId).orElse(null);
		if (existing != null) {
			if (!existing.isAsker(askerId)) {
				throw new BusinessException(CommonErrorCode.CONFLICT, "이미 사용된 영수증입니다.");
			}
			return existing;
		}
		if (!askerWallet.equalsIgnoreCase(users.findActiveUser(askerId).walletAddress())
				|| !mentorWallet.equalsIgnoreCase(users.findActiveUser(mentorId).walletAddress())) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "확인 중 지갑 주소가 변경되었습니다.");
		}
		return threads.saveAndFlush(MentoringThread.escrowed(
				askerId, mentorId, (long) styleId, artworkId, question, price,
				now, requestId, txHash));
	}
}
