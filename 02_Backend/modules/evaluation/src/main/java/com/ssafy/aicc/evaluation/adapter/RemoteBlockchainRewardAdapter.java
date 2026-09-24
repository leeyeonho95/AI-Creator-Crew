package com.ssafy.aicc.evaluation.adapter;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.reward.RewardRequestClient;
import com.ssafy.aicc.evaluation.reward.RewardRequestClient.RewardRequest;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.adapter.RewardDispatchLedger.Kind;
import com.ssafy.aicc.evaluation.adapter.RewardDispatchLedger.Outcome;
import com.ssafy.aicc.evaluation.application.RewardPort;
import com.ssafy.aicc.evaluation.readmodel.MemberRewardRecipients;

/**
 * 투표 세션 보상을 Blockchain Service 로 넘긴다.
 *
 * <p><b>Blockchain Service 장애가 투표 완료를 막지 않는다.</b> 닿지 않으면 {@code REWARD_STATUS_UNKNOWN} 으로
 * 완료 화면을 보여 주고(모놀리스와 같은 응답), 청구는 {@code reward_dispatched_at} 이 빈 채로 남아
 * {@link RemoteRewardDispatchReconciler} 가 같은 claimId 로 다시 보낸다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class RemoteBlockchainRewardAdapter implements RewardPort {
	private static final Logger log = LoggerFactory.getLogger(RemoteBlockchainRewardAdapter.class);

	private final MemberRewardRecipients users;
	private final RewardRequestClient blockchain;
	private final RewardDispatchLedger ledger;
	private final Clock clock;

	RemoteBlockchainRewardAdapter(
			MemberRewardRecipients users, RewardRequestClient blockchain, RewardDispatchLedger ledger,
			Clock clock) {
		this.users = users;
		this.blockchain = blockchain;
		this.ledger = ledger;
		this.clock = clock;
	}

	@Override
	public RewardOutcome requestSessionReward(long claimId, long userId, int completedPairs) {
		// 지갑·상태는 Evaluation 회원 읽기 모델에서 본다(MSA 4단계). 판정은 Identity findActiveUser 와 같다
		String walletAddress = users.walletOfActiveMember(userId);
		if (walletAddress == null) {
			ledger.close(Kind.SESSION, claimId, Outcome.WALLET_NOT_LINKED, null);
			return RewardOutcome.walletNotLinked();
		}
		RewardRequest request;
		try {
			request = blockchain.session(claimId, userId, walletAddress, completedPairs);
		} catch (BusinessException exception) {
			if (exception.errorCode() == CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE) {
				log.warn("세션 보상 요청을 넘기지 못했다. 재전송 대기 claimId={}", claimId);
				if (ledger.retryLater(Kind.SESSION, claimId, "EXTERNAL_SERVICE_UNAVAILABLE", clock.instant())) {
					log.error("REWARD_DISPATCH_EXHAUSTED 보상 재전송 한도를 넘어 운영 재처리 목록으로 옮긴다 claimId={}", claimId);
				}
				return RewardOutcome.unknown();
			}
			// 400 VALIDATION_FAILED·409 IDEMPOTENCY_CONFLICT: 같은 claimId 로 다시 보내도 같은 답이다. 재전송하지 않고
			// 운영 재처리 목록(FAILED)에 올린다
			ledger.close(Kind.SESSION, claimId, Outcome.FAILED, "REJECTED: " + exception.errorCode().code());
			log.error("REWARD_DISPATCH_REJECTED 세션 보상 요청이 거절됐다 claimId={} code={}",
					claimId, exception.errorCode());
			return RewardOutcome.failed();
		}
		ledger.close(Kind.SESSION, claimId, Outcome.DELIVERED, null);
		return switch (request.status()) {
			case "REQUESTED", "SUBMITTING", "SUBMITTED", "CONFIRMING" -> RewardOutcome.pending();
			case "CONFIRMED" -> RewardOutcome.confirmed(completedPairs);
			case "UNKNOWN" -> RewardOutcome.unknown();
			case "REJECTED" -> rejected(request.errorCode(), completedPairs);
			case "VOIDED" -> RewardOutcome.failed();
			default -> throw new IllegalStateException("Unknown Blockchain Service status: " + request.status());
		};
	}

	@Override
	public void withheld(long claimId) {
		// 제재 보류는 끝난 상태다. 제재가 풀려도 이 청구는 자동으로 나가지 않는다(결정 #33)
		ledger.close(Kind.SESSION, claimId, Outcome.WITHHELD_SANCTION, null);
	}

	private static RewardOutcome rejected(String errorCode, int completedPairs) {
		if ("ALREADY_REWARDED".equals(errorCode)) {
			return RewardOutcome.confirmed(completedPairs);
		}
		if ("DAILY_CAP_EXCEEDED".equals(errorCode)) {
			return RewardOutcome.dailyCapExceeded();
		}
		return RewardOutcome.failed();
	}
}
