package com.ssafy.aicc.evaluation.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.RewardEligibilityPort;
import com.ssafy.aicc.identity.remote.IdentitySanctionClient;

@Component
@ConditionalOnProperty(prefix = "aicc.sanction.remote", name = "enabled", havingValue = "true")
class RemoteSanctionRewardEligibility implements RewardEligibilityPort {
	private final IdentitySanctionClient identity;

	RemoteSanctionRewardEligibility(IdentitySanctionClient identity) {
		this.identity = identity;
	}

	@Override
	public boolean isRewardBlocked(long userId) {
		return identity.isRewardBlocked(userId);
	}
}
