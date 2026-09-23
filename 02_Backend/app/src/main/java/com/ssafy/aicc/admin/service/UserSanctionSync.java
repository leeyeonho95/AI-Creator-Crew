package com.ssafy.aicc.admin.service;

import java.time.Instant;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.admin.domain.UserSanctionStatus;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.repository.UserRepository;

/**
 * 제재 단계를 계정 상태에 반영한다(SC-31).
 *
 * <p><b>왜 두 곳에 쓰는가.</b> {@code user_sanctions} 는 운영자의 판단을 남기는 표이고,
 * {@code users.status} 는 서비스가 실제로 막는 자리다. 정지를 기록만 하면 그 사람은 계속
 * 로그인하고 투표한다 - {@code JwtAuthTokenService} 와 {@code BlockchainRewardAdapter} 가
 * 둘 다 {@code users.status} 를 본다.
 *
 * <p><b>REVIEW·REWARD_BLOCKED 는 계정을 건드리지 않는다.</b> 보상만 멈추는 단계이고
 * 로그인까지 막으면 단계를 나눈 의미가 없다. 그쪽은 {@code SanctionRewardEligibility} 가 본다.
 *
 * <p><b>이미 발급된 토큰은 이 자리에서 못 막는다.</b> JWT 가 status 를 클레임으로 들고 있어
 * 만료까지는 통과한다. 즉시 끊으려면 폐기 목록이 필요한데 그건 인증 설계의 결정이라 여기서
 * 하지 않는다 - 다음 세션 갱신부터 막힌다.
 */
@Component
class UserSanctionSync {

	private final UserRepository users;

	UserSanctionSync(UserRepository users) {
		this.users = users;
	}

	@Transactional
	void apply(long userId, UserSanctionStatus status, Instant now) {
		if (status != UserSanctionStatus.SUSPENDED && status != UserSanctionStatus.NORMAL) {
			return;
		}
		User user = users.findById(userId).orElse(null);
		if (user == null) {
			return;
		}
		if (status == UserSanctionStatus.SUSPENDED) {
			user.suspend(now);
		} else {
			user.restoreActive(now);
		}
		// saveAndFlush 여야 한다. 바로 뒤의 조회가 JPA 가 아니라 raw SQL 이고, Hibernate 는
		// JPQL 앞에서만 자동 flush 한다 - 그냥 두면 방금 바꾼 상태를 그 조회가 못 본다.
		users.saveAndFlush(user);
	}
}
