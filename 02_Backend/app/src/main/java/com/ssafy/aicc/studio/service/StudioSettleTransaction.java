package com.ssafy.aicc.studio.service;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.studio.domain.StudioJobStatus;
import com.ssafy.aicc.studio.repository.StudioGenerateJobRepository;

@Component
class StudioSettleTransaction {
	private final StudioGenerateJobRepository jobs;
	private final CurrentUserQueryService users;

	StudioSettleTransaction(StudioGenerateJobRepository jobs, CurrentUserQueryService users) {
		this.jobs = jobs;
		this.users = users;
	}

	@Transactional
	void markSettled(UUID requestId, long userId, String verifiedWallet, String txHash, Instant now) {
		StudioGenerateJob job = jobs.lockByRequestId(requestId)
				.filter(found -> found.getUserId() == userId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND,
						"생성 요청을 찾을 수 없습니다."));
		if (job.getSettledAt() != null) {
			if (!job.getSettleTxHash().equalsIgnoreCase(txHash)) {
				throw new BusinessException(CommonErrorCode.CONFLICT,
						"이미 다른 영수증으로 정산된 생성입니다.");
			}
			return;
		}
		if (job.getStatus() != StudioJobStatus.SUCCEEDED
				|| !verifiedWallet.equalsIgnoreCase(users.findActiveUser(userId).walletAddress())) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "정산할 수 있는 생성이 아닙니다.");
		}
		job.settle(txHash, now);
		jobs.flush();
	}
}
