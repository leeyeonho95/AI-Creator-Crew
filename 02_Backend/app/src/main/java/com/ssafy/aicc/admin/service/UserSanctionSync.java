package com.ssafy.aicc.admin.service;

import java.time.Instant;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.admin.domain.UserSanctionStatus;
import com.ssafy.aicc.identity.application.UserStatusService;

/**
 * 제재 단계를 계정 상태에 반영한다(SC-31).
 *
 * <p><b>왜 두 곳에 쓰는가.</b> {@code user_sanctions} 는 운영자의 판단을 남기는 표이고,
 * {@code users.status} 는 서비스가 실제로 막는 자리다. 정지를 기록만 하면 그 사람은 계속
 * 로그인하고 투표한다 - {@code CurrentUserQueryService} 와 보상 어댑터가 {@code users.status} 를 본다.
 *
 * <p><b>계정 상태는 Identity 가 바꾼다.</b> 여기서 {@code users} 에 직접 쓰지 않고
 * {@link UserStatusService} 를 부른다. Identity 가 서비스로 분리되면 이 자리가 내부 API 호출이 된다.
 *
 * <p><b>REVIEW·REWARD_BLOCKED 는 계정을 건드리지 않는다.</b> 보상만 멈추는 단계이고
 * 로그인까지 막으면 단계를 나눈 의미가 없다. 그쪽은 {@code SanctionRewardEligibility} 가 본다.
 *
 * <p><b>로그인 중인 사람은 아직 막지 못한다.</b> Access Token 이 status 를 클레임으로 들고 있어
 * 만료까지 통과하고, Refresh 회전도 옛 토큰의 클레임으로 새 토큰을 만들어 DB 상태를 다시 보지
 * 않는다. 갱신을 계속하는 한 로그인이 유지된다. Refresh 회전의 상태 재확인과 세션 폐기는
 * {@code features/identity/msa-identity-service.md} §5.5 에서 고친다.
 */
@Component
class UserSanctionSync {

	private final UserStatusService userStatus;

	UserSanctionSync(UserStatusService userStatus) {
		this.userStatus = userStatus;
	}

	void apply(long userId, UserSanctionStatus status, Instant now) {
		if (status == UserSanctionStatus.SUSPENDED) {
			userStatus.suspend(userId, now);
		} else if (status == UserSanctionStatus.NORMAL) {
			userStatus.restoreActive(userId, now);
		}
	}
}
