package com.ssafy.aicc.evaluation.adapter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient.RequestSnapshot;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.application.RewardPort;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;

/**
 * 투표 세션 보상을 Blockchain Service 로 넘긴다.
 *
 * <p><b>Blockchain Service 장애가 투표 완료를 막지 않는다.</b> 닿지 않으면 {@code REWARD_STATUS_UNKNOWN} 으로
 * 완료 화면을 보여 주고(모놀리스와 같은 응답), 청구는 {@code reward_dispatched_at} 이 빈 채로 남아
 * {@link RemoteRewardDispatchReconciler} 가 같은 claimId 로 다시 보낸다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteBlockchainRewardAdapter implements RewardPort {
	private static final Logger log = LoggerFactory.getLogger(RemoteBlockchainRewardAdapter.class);

	private final CurrentUserQueryService users;
	private final BlockchainRemoteClient blockchain;
	private final RewardDispatchLedger ledger;

	RemoteBlockchainRewardAdapter(
			CurrentUserQueryService users, BlockchainRemoteClient blockchain, RewardDispatchLedger ledger) {
		this.users = users;
		this.blockchain = blockchain;
		this.ledger = ledger;
	}

	@Override
	public RewardOutcome requestSessionReward(long claimId, long userId, int completedPairs) {
		CurrentUserResult user = users.findActiveUser(userId);
		if (user.walletAddress() == null) {
			ledger.sessionDispatched(claimId);
			return RewardOutcome.walletNotLinked();
		}
		RequestSnapshot request;
		try {
			request = blockchain.session(claimId, userId, user.walletAddress(), completedPairs);
		} catch (BusinessException exception) {
			if (exception.errorCode() == CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE) {
				log.warn("세션 보상 요청을 넘기지 못했다. 재전송 대기 claimId={}", claimId);
				return RewardOutcome.unknown();
			}
			// 400·409: 같은 claimId 로 다시 보내도 같은 답이다. 재전송하지 않는다
			ledger.sessionDispatched(claimId);
			log.error("REWARD_DISPATCH_REJECTED 세션 보상 요청이 거절됐다 claimId={} code={}",
					claimId, exception.errorCode());
			return RewardOutcome.failed();
		}
		ledger.sessionDispatched(claimId);
		return switch (request.status()) {
			case "REQUESTED", "SUBMITTING", "SUBMITTED", "CONFIRMING" -> RewardOutcome.pending();
			case "CONFIRMED" -> RewardOutcome.confirmed(completedPairs);
			case "UNKNOWN" -> RewardOutcome.unknown();
			case "REJECTED" -> rejected(request.errorCode(), completedPairs);
			case "VOIDED" -> RewardOutcome.failed();
			default -> throw new IllegalStateException("Unknown Blockchain Service status: " + request.status());
		};
	}

	@Override
	public void withheld(long claimId) {
		ledger.sessionDispatched(claimId);
	}

	private static RewardOutcome rejected(String errorCode, int completedPairs) {
		if ("ALREADY_REWARDED".equals(errorCode)) {
			return RewardOutcome.confirmed(completedPairs);
		}
		if ("DAILY_CAP_EXCEEDED".equals(errorCode)) {
			return RewardOutcome.dailyCapExceeded();
		}
		return RewardOutcome.failed();
	}
}
