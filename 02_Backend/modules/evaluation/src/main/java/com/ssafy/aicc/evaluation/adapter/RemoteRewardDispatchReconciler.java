package com.ssafy.aicc.evaluation.adapter;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.adapter.RewardDispatchLedger.PendingClaim;
import com.ssafy.aicc.evaluation.application.RewardEligibilityPort;

/**
 * Blockchain Service 에 못 넘긴 투표·게임 보상 청구를 같은 claimId 로 다시 보낸다(MSA 1단계, 이슈 3).
 *
 * <p>완료 요청 안에서 원격 호출이 연결 실패·timeout 으로 끝나면 {@code reward_dispatched_at} 이 빈 채로
 * 남는다. 이 worker 가 끝난 지 {@code grace} 가 지난 것만 골라 어댑터를 다시 부르고, 어댑터가 넘긴 뒤에
 * 장부를 적는다. claimId 가 Blockchain Service·체인 양쪽의 멱등키라 완료 요청과 겹쳐도 한 번만 지급된다.
 *
 * <p>투표는 제재를 <b>지금</b> 다시 본다. 완료 때 제재로 보류된 것은 {@code withheld} 로 이미 적혀 여기
 * 오지 않는다. 게임은 원래 제재를 보지 않으므로 여기서도 보지 않는다.
 *
 * <p>항목별 예외는 로그만 남기고 다음 순회에서 다시 본다. 사용자가 정지·탈퇴(403·401)면 완료 요청도
 * 보상하지 못했을 것이므로 적고 넘긴다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
// 재전송 worker 는 한 실행 파일에서만 돌린다. MSA 스택은 evaluation-service 가 돌리고 호스트 app 은 끈다(4단계)
@ConditionalOnProperty(prefix = "aicc.blockchain.reward-dispatch", name = "enabled", havingValue = "true",
		matchIfMissing = true)
public class RemoteRewardDispatchReconciler {
	private static final Logger log = LoggerFactory.getLogger(RemoteRewardDispatchReconciler.class);

	private final RewardDispatchLedger ledger;
	private final RemoteBlockchainRewardAdapter sessionRewards;
	private final RemoteBlockchainGameRewardAdapter gameRewards;
	private final RewardEligibilityPort eligibility;
	private final Clock clock;
	private final Duration grace;
	private final int batchSize;
	private long sessionCursor;
	private long gameCursor;

	RemoteRewardDispatchReconciler(
			RewardDispatchLedger ledger,
			RemoteBlockchainRewardAdapter sessionRewards,
			RemoteBlockchainGameRewardAdapter gameRewards,
			RewardEligibilityPort eligibility,
			Clock clock,
			@Value("${aicc.blockchain.reward-dispatch.grace:2m}") Duration grace,
			@Value("${aicc.blockchain.reward-dispatch.reconciliation-batch-size:50}") int batchSize
	) {
		if (batchSize <= 0) throw new IllegalArgumentException("reward dispatch batch size must be positive");
		if (grace.isNegative()) throw new IllegalArgumentException("reward dispatch grace must not be negative");
		this.ledger = ledger;
		this.sessionRewards = sessionRewards;
		this.gameRewards = gameRewards;
		this.eligibility = eligibility;
		this.clock = clock;
		this.grace = grace;
		this.batchSize = batchSize;
	}

	@Scheduled(fixedDelayString = "${aicc.blockchain.reward-dispatch.reconciliation-delay:1m}",
			initialDelayString = "${aicc.blockchain.reward-dispatch.reconciliation-delay:1m}")
	public void reconcile() {
		reconcileSessions();
		reconcileGames();
	}

	void reconcileSessions() {
		List<PendingClaim> batch = ledger.pendingSessions(sessionCursor, clock.instant().minus(grace), batchSize);
		if (batch.isEmpty()) {
			sessionCursor = 0;
			return;
		}
		for (PendingClaim claim : batch) {
			sessionCursor = claim.claimId();
			try {
				if (eligibility.isRewardBlocked(claim.userId())) {
					sessionRewards.withheld(claim.claimId());
					continue;
				}
				sessionRewards.requestSessionReward(claim.claimId(), claim.userId(), claim.amount());
			} catch (BusinessException exception) {
				if (inactiveUser(exception)) {
					ledger.sessionDispatched(claim.claimId());
					log.warn("비활성 사용자의 세션 보상은 보내지 않는다 claimId={}", claim.claimId());
				} else {
					log.error("세션 보상 재전송 실패 claimId={}", claim.claimId(), exception);
				}
			} catch (RuntimeException exception) {
				log.error("세션 보상 재전송 실패 claimId={}", claim.claimId(), exception);
			}
		}
	}

	void reconcileGames() {
		List<PendingClaim> batch = ledger.pendingGames(gameCursor, clock.instant().minus(grace), batchSize);
		if (batch.isEmpty()) {
			gameCursor = 0;
			return;
		}
		for (PendingClaim claim : batch) {
			gameCursor = claim.claimId();
			try {
				gameRewards.grant(claim.claimId(), claim.userId(), claim.amount());
			} catch (BusinessException exception) {
				if (inactiveUser(exception)) {
					ledger.gameDispatched(claim.claimId());
					log.warn("비활성 사용자의 게임 보상은 보내지 않는다 claimId={}", claim.claimId());
				} else {
					log.error("게임 보상 재전송 실패 claimId={}", claim.claimId(), exception);
				}
			} catch (RuntimeException exception) {
				log.error("게임 보상 재전송 실패 claimId={}", claim.claimId(), exception);
			}
		}
	}

	private static boolean inactiveUser(BusinessException exception) {
		return exception.errorCode() == CommonErrorCode.FORBIDDEN
				|| exception.errorCode() == CommonErrorCode.UNAUTHENTICATED;
	}
}
