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
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.identity.application.SignupRewardTrigger;

/**
 * outbox 를 켜지 않은 {@code app} 의 가입 보상. 전환 전 동작 그대로다.
 *
 * <ul>
 *   <li>원격 모드 — Blockchain Service 를 한 번 부른다. 실패하면 로그만 남는다</li>
 *   <li>로컬 모드 — app 의 Blockchain 모듈로 요청을 저장하고 제출한다</li>
 * </ul>
 *
 * <p>원격 모드의 실패는 다시 보낼 수단이 없어 보상이 사라질 수 있다. outbox 를 켜면
 * ({@code IDENTITY_OUTBOX_WALLET_LINKED_ENABLED=true}) 이 클래스 대신 outbox 가 전달을 보장한다.
 */
@Service
@ConditionalOnProperty(
		prefix = "aicc.identity.outbox", name = "wallet-linked-enabled", havingValue = "false", matchIfMissing = true)
public class LegacySignupRewardTrigger implements SignupRewardTrigger {

	private static final Logger log = LoggerFactory.getLogger(LegacySignupRewardTrigger.class);

	private final AccruedRewardService accruedRewardService;
	private final ObjectProvider<AccruedRewardSubmissionService> submissionServiceProvider;
	private final ObjectProvider<BlockchainRemoteClient> remoteClientProvider;

	public LegacySignupRewardTrigger(
			AccruedRewardService accruedRewardService,
			ObjectProvider<AccruedRewardSubmissionService> submissionServiceProvider,
			ObjectProvider<BlockchainRemoteClient> remoteClientProvider
	) {
		this.accruedRewardService = accruedRewardService;
		this.submissionServiceProvider = submissionServiceProvider;
		this.remoteClientProvider = remoteClientProvider;
	}

	@Override
	public void walletLinked(long userId, String walletAddress) {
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
