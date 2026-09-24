package com.ssafy.aicc.identity.application;

import java.time.Instant;
import java.util.function.Consumer;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.outbox.IdentityOutbox;
import com.ssafy.aicc.identity.repository.UserRepository;

/**
 * 계정 상태 변경. {@code users.status} 를 바꾸는 곳은 여기 하나다.
 *
 * <p>관리자 제재처럼 다른 기능이 계정 상태를 바꿔야 할 때 {@link UserRepository} 를 직접 쓰지 않고
 * 이 서비스를 부른다. Identity 가 서비스로 분리되면 내부 API
 * ({@code POST /internal/v1/users/{userId}/status}) 가 이 자리를 대신한다
 * ({@code features/identity/msa-identity-service.md} §6.1).
 *
 * <p>없는 사용자와 이미 그 상태인 사용자는 조용히 넘긴다. 상태 전이 규칙은 {@link User} 에 있다.
 */
@Service
public class UserStatusService {

	private final UserRepository users;
	private final IdentityOutbox outbox;

	public UserStatusService(UserRepository users, IdentityOutbox outbox) {
		this.users = users;
		this.outbox = outbox;
	}

	/** ACTIVE 만 정지한다. @return 이번 호출이 ACTIVE 계정을 정지시켰으면 true */
	@Transactional
	public boolean suspend(long userId, Instant now) {
		return change(userId, user -> user.suspend(now));
	}

	/** SUSPENDED 만 되돌린다. 탈퇴 계정은 되살리지 않는다. @return 이번 호출이 되살렸으면 true */
	@Transactional
	public boolean restoreActive(long userId, Instant now) {
		return change(userId, user -> user.restoreActive(now));
	}

	private boolean change(long userId, Consumer<User> transition) {
		User user = users.findById(userId).orElse(null);
		if (user == null) {
			return false;
		}
		UserStatus before = user.getStatus();
		transition.accept(user);
		// saveAndFlush 여야 한다. 호출한 쪽이 같은 트랜잭션에서 곧바로 raw SQL 로 상태를 다시 읽는데,
		// Hibernate 는 JPQL 앞에서만 자동 flush 한다 - 그냥 두면 방금 바꾼 상태를 그 조회가 못 본다.
		users.saveAndFlush(user);
		// 상태가 실제로 바뀐 때만 알린다. 이미 그 상태면 조용히 넘기는 규칙과 같다
		if (user.getStatus() != before) {
			outbox.appendProfileChanged(user.getId());
			return true;
		}
		return false;
	}
}
