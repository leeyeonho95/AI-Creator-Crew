package com.ssafy.aicc.evaluation.adapter;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.RewardEligibilityPort;

/**
 * 제재 단계로 보상 지급 여부를 판정한다(SC-31 · QLT-05).
 *
 * <p><b>REVIEW 는 막지 않는다.</b> 지켜보는 단계이고 아직 어뷰징으로 단정하지 않았다 - 여기서
 * 막으면 「검토 대상」이 사실상 보상 차감과 같아져서 단계를 넷으로 나눈 의미가 없다.
 *
 * <p>{@code SUSPENDED} 도 여기서 막는다. 정지는 {@code users.status} 로도 막히지만
 * ({@code BlockchainRewardAdapter} 가 {@code findActiveUser} 를 부른다) 그건 체인 연동이
 * 켜져 있을 때만이다. 판정 하나가 두 경로 모두에서 같은 뜻이어야 한다.
 *
 * <p>JdbcClient 를 쓰는 이유는 {@code user_sanctions} 가 admin 모듈의 표이고 evaluation 은
 * 그 Entity 를 알지 못하기 때문이다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.sanction.remote", name = "enabled",
		havingValue = "false", matchIfMissing = true)
class SanctionRewardEligibility implements RewardEligibilityPort {

	private final JdbcClient jdbcClient;

	SanctionRewardEligibility(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public boolean isRewardBlocked(long userId) {
		return jdbcClient.sql("""
				SELECT count(*)
				FROM user_sanctions
				WHERE user_id = :userId
				AND status IN ('REWARD_BLOCKED', 'SUSPENDED')
				""")
				.param("userId", userId)
				.query(Long.class)
				.single() > 0;
	}
}
