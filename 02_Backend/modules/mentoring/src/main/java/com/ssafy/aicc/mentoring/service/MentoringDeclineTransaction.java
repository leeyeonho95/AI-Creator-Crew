package com.ssafy.aicc.mentoring.service;

import java.math.BigInteger;
import java.time.Clock;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.mentoring.domain.MentoringStatus;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.repository.MentoringThreadRepository;

@Component
class MentoringDeclineTransaction {
	private final MentoringThreadRepository threads;
	private final Clock clock;

	MentoringDeclineTransaction(MentoringThreadRepository threads, Clock clock) {
		this.threads = threads;
		this.clock = clock;
	}

	@Transactional
	MentoringThread decline(long mentorId, long threadId, BigInteger verifiedRequestId, String txHash) {
		MentoringThread thread = threads.lockById(threadId)
				.filter(found -> found.isMentor(mentorId))
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND,
						"요청을 찾을 수 없습니다."));
		if (thread.getStatus() != MentoringStatus.PENDING
				|| !verifiedRequestId.equals(thread.getEscrowRequestId())) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "이미 처리되었거나 예치 번호가 변경된 요청입니다.");
		}
		thread.decline(clock.instant(), txHash);
		return thread;
	}
}
