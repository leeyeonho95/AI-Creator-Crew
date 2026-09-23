package com.ssafy.aicc.evaluation.adapter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient.RequestSnapshot;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome;
import com.ssafy.aicc.evaluation.game.GameRewardPort;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;

/**
 * 안목 게임 보상을 Blockchain Service 로 넘긴다. 장애·재전송 규칙은 {@link RemoteBlockchainRewardAdapter} 와 같다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteBlockchainGameRewardAdapter implements GameRewardPort {
	private static final Logger log = LoggerFactory.getLogger(RemoteBlockchainGameRewardAdapter.class);

	private final CurrentUserQueryService users;
	private final BlockchainRemoteClient blockchain;
	private final RewardDispatchLedger ledger;

	RemoteBlockchainGameRewardAdapter(
			CurrentUserQueryService users, BlockchainRemoteClient blockchain, RewardDispatchLedger ledger) {
		this.users = users;
		this.blockchain = blockchain;
		this.ledger = ledger;
	}

	@Override
	public RewardOutcome grant(long claimId, long userId, int tokens) {
		CurrentUserResult user = users.findActiveUser(userId);
		if (user.walletAddress() == null) {
			ledger.gameDispatched(claimId);
			return RewardOutcome.walletNotLinked();
		}
		RequestSnapshot request;
		try {
			request = blockchain.game(claimId, userId, user.walletAddress(), tokens);
		} catch (BusinessException exception) {
			if (exception.errorCode() == CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE) {
				log.warn("게임 보상 요청을 넘기지 못했다. 재전송 대기 claimId={}", claimId);
				return RewardOutcome.unknown();
			}
			ledger.gameDispatched(claimId);
			log.error("REWARD_DISPATCH_REJECTED 게임 보상 요청이 거절됐다 claimId={} code={}",
					claimId, exception.errorCode());
			return RewardOutcome.failed();
		}
		ledger.gameDispatched(claimId);
		return switch (request.status()) {
			case "REQUESTED", "SUBMITTING", "SUBMITTED", "CONFIRMING" -> RewardOutcome.pending();
			case "CONFIRMED" -> RewardOutcome.confirmedTokens(tokens);
			case "UNKNOWN" -> RewardOutcome.unknown();
			case "REJECTED" -> rejected(request.errorCode(), tokens);
			case "VOIDED" -> RewardOutcome.failed();
			default -> throw new IllegalStateException("Unknown Blockchain Service status: " + request.status());
		};
	}

	private static RewardOutcome rejected(String errorCode, int tokens) {
		if ("ALREADY_REWARDED".equals(errorCode)) {
			return RewardOutcome.confirmedTokens(tokens);
		}
		if ("DAILY_CAP_EXCEEDED".equals(errorCode)) {
			return RewardOutcome.dailyCapExceeded();
		}
		return RewardOutcome.failed();
	}
}
