package com.ssafy.aicc.evaluation.application;

/**
 * 이 사용자에게 활동 보상을 지급해도 되는가(QLT-05).
 *
 * <p>evaluation 은 <b>왜</b> 막혔는지 모른다. 제재 단계는 운영의 개념이고 여기서는 지급 여부만
 * 묻는다 - 그래야 판정 규칙이 바뀌어도 투표 쪽 코드를 건드리지 않는다.
 */
public interface RewardEligibilityPort {

	boolean isRewardBlocked(long userId);
}
