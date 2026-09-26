package com.ssafy.aicc.evaluation.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.RewardEligibilityPort;
import com.ssafy.aicc.identity.application.SanctionService;

/**
 * 제재 단계로 보상 지급 여부를 판정한다(SC-31 · QLT-05). 같은 프로세스(app)에서는 Identity 의 제재 정책을 바로 묻는다
 * (결정 #35). evaluation-service 는 같은 판정을 Identity 내부 API 로 받는다({@code RemoteSanctionRewardEligibility}).
 *
 * <p><b>REVIEW 는 막지 않는다.</b> 지켜보는 단계이고 아직 어뷰징으로 단정하지 않았다. {@code SUSPENDED} 도 여기서 막는다 —
 * 정지는 {@code users.status} 로도 막히지만 그건 체인 연동이 켜져 있을 때만이다. 판정 하나가 두 경로 모두에서 같은 뜻이어야
 * 한다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.sanction.remote", name = "enabled",
		havingValue = "false", matchIfMissing = true)
class SanctionRewardEligibility implements RewardEligibilityPort {

	private final SanctionService sanctions;

	SanctionRewardEligibility(SanctionService sanctions) {
		this.sanctions = sanctions;
	}

	@Override
	public boolean isRewardBlocked(long userId) {
		return sanctions.rewardBlocked(userId);
	}
}
