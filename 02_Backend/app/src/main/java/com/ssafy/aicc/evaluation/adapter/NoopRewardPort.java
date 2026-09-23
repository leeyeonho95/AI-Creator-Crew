package com.ssafy.aicc.evaluation.adapter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.RewardPort;

/**
 * Token 연동 전 {@link RewardPort} 구현. 아무것도 지급하지 않고 청구만 기록한다.
 * `claimId`는 이미 `play_sessions.reward_claim_id`에 저장돼 있으므로, 연동 후 이 로그가 없어도
 * 미지급 세션을 DB에서 다시 찾아 청구할 수 있다.
 */
@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain",
		name = {"enabled", "remote.enabled"},
		havingValue = "false",
		matchIfMissing = true
)
class NoopRewardPort implements RewardPort {

	private static final Logger log = LoggerFactory.getLogger(NoopRewardPort.class);

	@Override
	public RewardOutcome requestSessionReward(long claimId, long userId, int completedPairs) {
		log.info("세션 보상 청구 보류 claimId={} userId={} completedPairs={}", claimId, userId, completedPairs);
		return RewardOutcome.notConnected();
	}
}
