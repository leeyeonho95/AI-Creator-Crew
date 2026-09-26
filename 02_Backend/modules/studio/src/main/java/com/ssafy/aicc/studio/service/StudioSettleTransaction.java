package com.ssafy.aicc.studio.service;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.studio.domain.StudioJobStatus;
import com.ssafy.aicc.studio.repository.StudioGenerateJobRepository;

/** 정산 장부를 닫는 짧은 트랜잭션. 원격(지갑·영수증) 확인은 부른 쪽이 이 밖에서 끝낸다 */
@Component
class StudioSettleTransaction {
	private final StudioGenerateJobRepository jobs;

	StudioSettleTransaction(StudioGenerateJobRepository jobs) {
		this.jobs = jobs;
	}

	@Transactional
	void markSettled(UUID requestId, long userId, String txHash, Instant now) {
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
		if (job.getStatus() != StudioJobStatus.SUCCEEDED) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "정산할 수 있는 생성이 아닙니다.");
		}
		job.settle(txHash, now);
		jobs.flush();
	}
}
