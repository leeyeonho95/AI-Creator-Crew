package com.ssafy.aicc.identity.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.application.AccruedRewardResult;
import com.ssafy.aicc.blockchain.application.AccruedRewardService;
import com.ssafy.aicc.blockchain.application.AccruedRewardSubmissionService;
import com.ssafy.aicc.blockchain.application.BlockchainSubmissionStateException;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.identity.application.WalletLinkService;
import com.ssafy.aicc.identity.outbox.IdentityOutboxProperties;

@Service
public class WalletLinkOrchestrationService {

	private static final Logger log = LoggerFactory.getLogger(WalletLinkOrchestrationService.class);

	private final WalletLinkService walletLinkService;
	private final AccruedRewardService accruedRewardService;
	private final ObjectProvider<AccruedRewardSubmissionService> submissionServiceProvider;
	private final ObjectProvider<BlockchainRemoteClient> remoteClientProvider;
	private final boolean walletLinkedOutbox;

	public WalletLinkOrchestrationService(
			WalletLinkService walletLinkService,
			AccruedRewardService accruedRewardService,
			ObjectProvider<AccruedRewardSubmissionService> submissionServiceProvider,
			ObjectProvider<BlockchainRemoteClient> remoteClientProvider,
			IdentityOutboxProperties outboxProperties,
			@Value("${aicc.blockchain.enabled:false}") boolean localBlockchainEnabled
	) {
		// 로컬 모드는 보상 요청을 app DB 에 저장하고, outbox 는 Blockchain Service 로 보낸다.
		// 둘 다 켜면 같은 지갑의 보상 요청이 두 저장소에 생긴다.
		if (outboxProperties.walletLinkedEnabled() && localBlockchainEnabled) {
			throw new IllegalStateException(
					"IDENTITY_OUTBOX_WALLET_LINKED_ENABLED and BLOCKCHAIN_ENABLED must not both be true");
		}
		this.walletLinkService = walletLinkService;
		this.accruedRewardService = accruedRewardService;
		this.submissionServiceProvider = submissionServiceProvider;
		this.remoteClientProvider = remoteClientProvider;
		this.walletLinkedOutbox = outboxProperties.walletLinkedEnabled();
	}

	public void link(Long userId, String rawWalletAddress) {
		String walletAddress = walletLinkService.link(userId, rawWalletAddress);
		if (walletLinkedOutbox) {
			// 지갑 연결과 같은 트랜잭션에서 identity.wallet-linked.v1 이 기록됐다. relay 가 가입 보상 요청을
			// 2xx 가 올 때까지 보낸다(msa-identity-service.md §6.3 B3). 여기서 직접 부르지 않는다.
			return;
		}
		BlockchainRemoteClient remoteClient = remoteClientProvider.getIfAvailable();
		if (remoteClient != null) {
			try {
				remoteClient.signup(userId, walletAddress);
			} catch (RuntimeException exception) {
				// 원격 요청이 실패해도 다시 보내지 않는다 — 이 경로에는 재전달 수단이 없다.
				// 요청이 닿지 않았으면 가입 보상이 사라진다. outbox 를 켜면 이 경로를 쓰지 않는다.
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
