package com.ssafy.aicc.evaluation.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.RewardEligibilityPort;
import com.ssafy.aicc.admin.remote.AdminSanctionClient;

@Component
@ConditionalOnProperty(prefix = "aicc.sanction.remote", name = "enabled", havingValue = "true")
class RemoteSanctionRewardEligibility implements RewardEligibilityPort {
	private final AdminSanctionClient sanctions;

	RemoteSanctionRewardEligibility(AdminSanctionClient sanctions) {
		this.sanctions = sanctions;
	}

	@Override
	public boolean isRewardBlocked(long userId) {
		return sanctions.isRewardBlocked(userId);
	}
}
