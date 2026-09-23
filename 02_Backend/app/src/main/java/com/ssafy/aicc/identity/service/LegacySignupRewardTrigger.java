package com.ssafy.aicc.identity.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.application.AccruedRewardResult;
import com.ssafy.aicc.blockchain.application.AccruedRewardService;
import com.ssafy.aicc.blockchain.application.AccruedRewardSubmissionService;
import com.ssafy.aicc.blockchain.application.BlockchainSubmissionStateException;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.identity.application.SignupRewardTrigger;

/** outbox 와 원격 모드를 사용하지 않는 기존 app의 로컬 Blockchain 가입 보상. */
@Service
@ConditionalOnProperty(
		prefix = "aicc.identity.outbox", name = "wallet-linked-enabled", havingValue = "false", matchIfMissing = true)
@ConditionalOnProperty(
		prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
public class LegacySignupRewardTrigger implements SignupRewardTrigger {

	private static final Logger log = LoggerFactory.getLogger(LegacySignupRewardTrigger.class);

	private final AccruedRewardService accruedRewardService;
	private final ObjectProvider<AccruedRewardSubmissionService> submissionServiceProvider;

	public LegacySignupRewardTrigger(
			AccruedRewardService accruedRewardService,
			ObjectProvider<AccruedRewardSubmissionService> submissionServiceProvider
	) {
		this.accruedRewardService = accruedRewardService;
		this.submissionServiceProvider = submissionServiceProvider;
	}

	@Override
	public void walletLinked(long userId, String walletAddress) {
		AccruedRewardSubmissionService submissionService = submissionServiceProvider.getIfAvailable();
		if (submissionService == null) {
			return;
		}

		try {
			AccruedRewardResult request = accruedRewardService.requestSignupReward(userId, walletAddress);
			if (request.status() == BlockchainRequestStatus.REQUESTED) {
				submitIfStillRequested(submissionService, request);
			}
		} catch (RuntimeException exception) {
			// 지갑 저장은 이미 커밋됐다. 블록체인 장애가 지갑 연결 결과를 뒤집지 않게 한다.
			log.error("가입 보상 연결 실패 userId={} walletAddress={}", userId, walletAddress, exception);
		}
	}

	private void submitIfStillRequested(
			AccruedRewardSubmissionService submissionService,
			AccruedRewardResult request
	) {
		try {
			submissionService.submit(request.requestId());
		} catch (BlockchainSubmissionStateException concurrentSubmission) {
			log.info("가입 보상 요청이 이미 처리 중입니다 requestId={}", request.requestId());
		}
	}
}
