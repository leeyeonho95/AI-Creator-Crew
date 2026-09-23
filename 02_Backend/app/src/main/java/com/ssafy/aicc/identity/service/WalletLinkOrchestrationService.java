package com.ssafy.aicc.identity.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.application.AccruedRewardResult;
import com.ssafy.aicc.blockchain.application.AccruedRewardService;
import com.ssafy.aicc.blockchain.application.AccruedRewardSubmissionService;
import com.ssafy.aicc.blockchain.application.BlockchainSubmissionStateException;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.identity.application.WalletLinkService;

@Service
public class WalletLinkOrchestrationService {

	private static final Logger log = LoggerFactory.getLogger(WalletLinkOrchestrationService.class);

	private final WalletLinkService walletLinkService;
	private final AccruedRewardService accruedRewardService;
	private final ObjectProvider<AccruedRewardSubmissionService> submissionServiceProvider;
	private final ObjectProvider<BlockchainRemoteClient> remoteClientProvider;

	public WalletLinkOrchestrationService(
			WalletLinkService walletLinkService,
			AccruedRewardService accruedRewardService,
			ObjectProvider<AccruedRewardSubmissionService> submissionServiceProvider,
			ObjectProvider<BlockchainRemoteClient> remoteClientProvider
	) {
		this.walletLinkService = walletLinkService;
		this.accruedRewardService = accruedRewardService;
		this.submissionServiceProvider = submissionServiceProvider;
		this.remoteClientProvider = remoteClientProvider;
	}

	public void link(Long userId, String rawWalletAddress) {
		String walletAddress = walletLinkService.link(userId, rawWalletAddress);
		BlockchainRemoteClient remoteClient = remoteClientProvider.getIfAvailable();
		if (remoteClient != null) {
			try {
				remoteClient.signup(userId, walletAddress);
			} catch (RuntimeException exception) {
				// The wallet link is committed; an ambiguous HTTP outcome must not trigger a second claim.
				log.error("가입 보상 원격 요청 실패 userId={}", userId, exception);
			}
			return;
		}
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
