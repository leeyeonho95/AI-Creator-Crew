package com.ssafy.aicc.admin.service;

import java.time.Instant;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.admin.account.AccountStatusOutbox;
import com.ssafy.aicc.admin.domain.UserSanctionStatus;
import com.ssafy.aicc.identity.application.UserStatusService;

/**
 * 제재 단계를 계정 상태에 반영한다(SC-31).
 *
 * <p><b>왜 두 곳에 쓰는가.</b> {@code user_sanctions} 는 운영자의 판단을 남기는 표이고,
 * {@code users.status} 는 서비스가 실제로 막는 자리다. 정지를 기록만 하면 그 사람은 계속
 * 로그인하고 투표한다 - {@code CurrentUserQueryService} 와 보상 어댑터가 {@code users.status} 를 본다.
 *
 * <p><b>계정 상태는 Identity 가 바꾼다.</b> 두 방식이 있다(결정 #30).
 * <ul>
 * <li>원격({@code aicc.sanction.account-status.remote.enabled=true}, MSA 스택): 같은 트랜잭션에서 의도를
 * {@link AccountStatusOutbox} 에 남기고 relay 가 커밋 뒤 Identity 내부 API 로 보낸다. app 은 {@code identity.users} 에
 * 쓰지 않는다. 전달까지 몇 초 걸리므로 응답의 상태 칸은 옛 값일 수 있다.
 * <li>같은 프로세스(기본, app 단독): {@link UserStatusService} 를 같은 트랜잭션에서 부른다.
 * </ul>
 *
 * <p><b>REVIEW·REWARD_BLOCKED 는 계정을 건드리지 않는다.</b> 보상만 멈추는 단계이고
 * 로그인까지 막으면 단계를 나눈 의미가 없다. 그쪽은 {@code SanctionRewardEligibility} 가 본다.
 *
 * <p><b>로그인 중인 사람은 다음 토큰 갱신에서 끊긴다.</b> {@code TokenRefreshService} 가 갱신할 때마다
 * DB 의 계정 상태를 다시 보고, 정지됐으면 그 세션을 폐기한다. 이미 발급된 Access Token 은 status 를
 * 클레임으로 들고 있어 만료까지(최대 15분) 통과한다 — {@code features/identity/msa-identity-service.md} §5.5.
 */
@Component
class UserSanctionSync {

	private final UserStatusService userStatus;
	private final AccountStatusOutbox outbox;
	private final boolean remote;

	UserSanctionSync(
			UserStatusService userStatus,
			AccountStatusOutbox outbox,
			@Value("${aicc.sanction.account-status.remote.enabled:false}") boolean remote
	) {
		this.userStatus = userStatus;
		this.outbox = outbox;
		this.remote = remote;
	}

	void apply(long userId, UserSanctionStatus status, String note, Instant now) {
		String target = switch (status) {
			case SUSPENDED -> "SUSPENDED";
			case NORMAL -> "ACTIVE";
			default -> null;
		};
		if (target == null) {
			return;
		}
		if (remote) {
			outbox.append(userId, target, note, now);
		} else if (status == UserSanctionStatus.SUSPENDED) {
			userStatus.suspend(userId, now);
		} else {
			userStatus.restoreActive(userId, now);
		}
	}
}
