package com.ssafy.aicc.identity.application;

import java.time.Clock;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.identity.domain.UserSanction;
import com.ssafy.aicc.identity.domain.UserSanctionStatus;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.identity.repository.UserRepository;
import com.ssafy.aicc.identity.repository.UserSanctionRepository;

/**
 * 어뷰징 제재 정책(SC-31, MSA 6단계 결정 #35). 제재 단계 판정·관리자·사유 기록, 계정 상태 반영, 보상 자격 판정을 Identity
 * 가 한 정책으로 책임진다.
 *
 * <ul>
 * <li>{@code NORMAL} — 제재 없음. 이 제재가 건 정지였으면 계정을 되살린다(탈퇴는 되살리지 않는다)
 * <li>{@code REVIEW} — 지켜보는 단계. 보상도 그대로 나간다
 * <li>{@code REWARD_BLOCKED} — 투표·게임은 할 수 있지만 토큰이 나가지 않는다(결정 #33)
 * <li>{@code SUSPENDED} — 계정 정지. 보상도 막는다
 * </ul>
 *
 * <p>제재 단계는 계정 상태({@code users.status})와 다른 축이다(V25). 기록과 계정 상태 변경은 한 트랜잭션이다 — 같은 서비스
 * 안의 일이라 결정 #30 의 outbox 가 필요 없다. 같은 단계를 다시 정해도 결과가 같다(한 사람에 판정은 한 행).
 */
@Service
public class SanctionService {

	private final UserSanctionRepository sanctions;
	private final UserRepository users;
	private final UserStatusService statuses;
	private final Clock clock;

	public SanctionService(
			UserSanctionRepository sanctions, UserRepository users, UserStatusService statuses, Clock clock) {
		this.sanctions = sanctions;
		this.users = users;
		this.statuses = statuses;
		this.clock = clock;
	}

	/**
	 * 제재 단계를 정하고 계정 상태를 맞춘다.
	 *
	 * <ul>
	 * <li>{@code SUSPENDED} 로 올리면 ACTIVE 계정을 정지하고, <b>이 제재가 정지시켰다</b>고 적는다. 이미 다른 길로 정지된
	 * 계정이면 적지 않는다(그 정지는 제재의 것이 아니다). 같은 단계를 다시 정해도 표시는 그대로 이어진다
	 * <li>그 밖의 단계({@code NORMAL}·{@code REVIEW}·{@code REWARD_BLOCKED})로 내리면, <b>이 제재가 건 정지만</b> 푼다 —
	 * 계정 상태 명령({@code POST /internal/v1/users/{id}/status})으로 따로 정지된 계정은 그대로 둔다. 탈퇴 계정은 되살리지
	 * 않는다({@link UserStatusService#restoreActive} 가 SUSPENDED 만 되돌린다)
	 * </ul>
	 *
	 * @throws BusinessException 사용자가 없으면 404 {@code USER_NOT_FOUND}
	 */
	@Transactional
	public void apply(long userId, UserSanctionStatus status, String note, long decidedBy) {
		if (!users.existsById(userId)) {
			throw new BusinessException(IdentityErrorCode.USER_NOT_FOUND);
		}
		if (userId == decidedBy) {
			throw new BusinessException(IdentityErrorCode.SELF_SANCTION_FORBIDDEN);
		}
		boolean heldBySanction = sanctions.findById(userId)
				.map(UserSanction::isAccountSuspendedBySanction)
				.orElse(false);
		boolean suspendedBySanction;
		// 정지는 계정 상태까지 바꿔야 실제로 막힌다 — JWT 갱신과 보상 경로가 users.status 를 본다
		if (status == UserSanctionStatus.SUSPENDED) {
			boolean suspendedNow = statuses.suspend(userId, clock.instant());
			suspendedBySanction = heldBySanction || suspendedNow;
		} else {
			if (heldBySanction) {
				statuses.restoreActive(userId, clock.instant());
			}
			suspendedBySanction = false;
		}
		sanctions.saveAndFlush(UserSanction.of(userId, status, note, decidedBy, suspendedBySanction));
	}

	/**
	 * 계정 상태 명령이 계정을 되살렸으면 제재가 쥔 정지 표시를 지운다. 그 뒤 따로 건 정지를 제재 단계를 내리면서 풀지 않게 한다
	 * (SUSPENDED 제재 → 명령으로 복구 → 명령으로 다시 정지 → 제재를 REVIEW 로 내려도 정지는 남는다).
	 */
	@Transactional
	public void releaseSuspensionHold(long userId) {
		sanctions.releaseSuspensionHold(userId);
	}

	/** REVIEW 는 막지 않는다 — 지켜보는 단계이고 아직 어뷰징으로 단정하지 않았다 */
	@Transactional(readOnly = true)
	public boolean rewardBlocked(long userId) {
		return current(userId)
				.map(status -> status == UserSanctionStatus.REWARD_BLOCKED || status == UserSanctionStatus.SUSPENDED)
				.orElse(false);
	}

	@Transactional(readOnly = true)
	public Optional<UserSanctionStatus> current(long userId) {
		return sanctions.findById(userId).map(UserSanction::getStatus);
	}
}
