package com.ssafy.aicc.evaluation.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient.RequestSnapshot;
import com.ssafy.aicc.evaluation.application.RewardPort;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteBlockchainRewardAdapter implements RewardPort {
	private final CurrentUserQueryService users;
	private final BlockchainRemoteClient blockchain;

	RemoteBlockchainRewardAdapter(CurrentUserQueryService users, BlockchainRemoteClient blockchain) {
		this.users = users;
		this.blockchain = blockchain;
	}

	@Override
	public RewardOutcome requestSessionReward(long claimId, long userId, int completedPairs) {
		CurrentUserResult user = users.findActiveUser(userId);
		if (user.walletAddress() == null) {
			return RewardOutcome.walletNotLinked();
		}
		RequestSnapshot request = blockchain.session(claimId, userId, user.walletAddress(), completedPairs);
		return switch (request.status()) {
			case "REQUESTED", "SUBMITTING", "SUBMITTED", "CONFIRMING" -> RewardOutcome.pending();
			case "CONFIRMED" -> RewardOutcome.confirmed(completedPairs);
			case "UNKNOWN" -> RewardOutcome.unknown();
			case "REJECTED" -> rejected(request.errorCode(), completedPairs);
			case "VOIDED" -> RewardOutcome.failed();
			default -> throw new IllegalStateException("Unknown Blockchain Service status: " + request.status());
		};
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
