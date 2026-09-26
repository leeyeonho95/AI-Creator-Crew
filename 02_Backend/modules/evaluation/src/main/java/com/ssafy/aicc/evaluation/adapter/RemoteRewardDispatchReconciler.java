package com.ssafy.aicc.evaluation.adapter;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.adapter.RewardDispatchLedger.Kind;
import com.ssafy.aicc.evaluation.adapter.RewardDispatchLedger.Outcome;
import com.ssafy.aicc.evaluation.adapter.RewardDispatchLedger.PendingClaim;
import com.ssafy.aicc.evaluation.application.RewardEligibilityPort;

/**
 * Blockchain Service 에 못 넘긴 투표·게임 보상 청구를 같은 claimId 로 다시 보낸다(MSA 1단계, 이슈 3).
 *
 * <p>완료 요청 안에서 원격 호출이 연결 실패·timeout 으로 끝나면 {@code reward_dispatched_at} 이 빈 채로
 * 남는다. 이 worker 가 끝난 지 {@code grace} 가 지난 것만 골라 어댑터를 다시 부르고, 어댑터가 넘긴 뒤에
 * 장부를 적는다. claimId 가 Blockchain Service·체인 양쪽의 멱등키라 완료 요청과 겹쳐도 한 번만 지급된다.
 *
 * <p>투표·게임 모두 제재(보상 차단)를 <b>지금</b> 다시 본다(결정 #33). 완료 때 제재로 보류된 것은 끝난 상태로 이미
 * 적혀 여기 오지 않는다.
 *
 * <p>일시 장애는 청구마다 시도 횟수·다음 시각을 적어 1분부터 1시간까지 늘려 다시 보내고, 약 24시간(30번)을 넘기면
 * FAILED 로 닫아 운영 재처리 목록에 올린다. 사용자가 정지·탈퇴(403·401)면 완료 요청도 보상하지 못했을 것이므로
 * 비활성으로 닫는다.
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
		Instant now = clock.instant();
		List<PendingClaim> batch = ledger.pendingSessions(sessionCursor, now.minus(grace), now, batchSize);
		if (batch.isEmpty()) {
			sessionCursor = 0;
			return;
		}
		for (PendingClaim claim : batch) {
			sessionCursor = claim.claimId();
			dispatch(Kind.SESSION, claim, () -> {
				if (eligibility.isRewardBlocked(claim.userId())) {
					sessionRewards.withheld(claim.claimId());
					return;
				}
				sessionRewards.requestSessionReward(claim.claimId(), claim.userId(), claim.amount());
			});
		}
	}

	void reconcileGames() {
		Instant now = clock.instant();
		List<PendingClaim> batch = ledger.pendingGames(gameCursor, now.minus(grace), now, batchSize);
		if (batch.isEmpty()) {
			gameCursor = 0;
			return;
		}
		for (PendingClaim claim : batch) {
			gameCursor = claim.claimId();
			// 게임도 보상 차단을 지금 다시 본다(결정 #33). 완료 때 보류된 것은 이미 끝난 상태라 여기 오지 않는다
			dispatch(Kind.GAME, claim, () -> {
				if (eligibility.isRewardBlocked(claim.userId())) {
					gameRewards.withheld(claim.claimId());
					return;
				}
				gameRewards.grant(claim.claimId(), claim.userId(), claim.amount());
			});
		}
	}

	/**
	 * 한 청구를 다시 보낸다. 어댑터가 결과(전달·지갑 없음·거절·일시 장애)를 장부에 적는다. 여기서는 어댑터 밖에서 난 것만
	 * 다룬다 — 비활성 계정은 끝난 상태로 닫고, 제재 판정 실패 같은 그 밖의 예외는 다음 시도로 미룬다.
	 */
	private void dispatch(Kind kind, PendingClaim claim, Runnable send) {
		try {
			send.run();
		} catch (BusinessException exception) {
			if (inactiveUser(exception)) {
				ledger.close(kind, claim.claimId(), Outcome.INACTIVE_MEMBER, exception.errorCode().code());
				log.warn("비활성 사용자의 보상은 보내지 않는다 kind={} claimId={}", kind, claim.claimId());
			} else {
				retryLater(kind, claim, exception.errorCode().code(), exception);
			}
		} catch (RuntimeException exception) {
			retryLater(kind, claim, exception.getClass().getSimpleName(), exception);
		}
	}

	private void retryLater(Kind kind, PendingClaim claim, String error, RuntimeException cause) {
		if (ledger.retryLater(kind, claim.claimId(), error, clock.instant())) {
			log.error("REWARD_DISPATCH_EXHAUSTED 보상 재전송 한도를 넘어 운영 재처리 목록으로 옮긴다 kind={} claimId={}",
					kind, claim.claimId(), cause);
		} else {
			log.warn("보상 재전송 실패, 다음에 다시 보낸다 kind={} claimId={} reason={}", kind, claim.claimId(), error);
		}
	}

	private static boolean inactiveUser(BusinessException exception) {
		return exception.errorCode() == CommonErrorCode.FORBIDDEN
				|| exception.errorCode() == CommonErrorCode.UNAUTHENTICATED;
	}
}
