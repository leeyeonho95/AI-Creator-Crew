package com.ssafy.aicc.evaluation.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient.RequestSnapshot;
import com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome;
import com.ssafy.aicc.evaluation.game.GameRewardPort;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteBlockchainGameRewardAdapter implements GameRewardPort {
	private final CurrentUserQueryService users;
	private final BlockchainRemoteClient blockchain;

	RemoteBlockchainGameRewardAdapter(CurrentUserQueryService users, BlockchainRemoteClient blockchain) {
		this.users = users;
		this.blockchain = blockchain;
	}

	@Override
	public RewardOutcome grant(long claimId, long userId, int tokens) {
		CurrentUserResult user = users.findActiveUser(userId);
		if (user.walletAddress() == null) {
			return RewardOutcome.walletNotLinked();
		}
		RequestSnapshot request = blockchain.game(claimId, userId, user.walletAddress(), tokens);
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
