package com.ssafy.aicc.evaluation.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.application.BlockchainSubmissionStateException;
import com.ssafy.aicc.blockchain.application.GameRewardResult;
import com.ssafy.aicc.blockchain.application.GameRewardService;
import com.ssafy.aicc.blockchain.application.GameRewardSubmission;
import com.ssafy.aicc.blockchain.application.GameRewardSubmissionService;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome;
import com.ssafy.aicc.evaluation.game.GameRewardPort;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;

/**
 * 안목 게임 보상을 체인으로 보낸다. {@link BlockchainRewardAdapter} 와 같은 골격이고 다른 곳은
 * 셋뿐이다 — 부르는 서비스, 세 번째 인자의 의미, 확정 금액을 만드는 방법.
 *
 * <p><b>세 번째 인자가 금액이다.</b> 투표는 쌍 수를 넘기고 단가를 컨트랙트가 곱하지만
 * ({@code claimSessionReward}), 게임은 난이도를 컨트랙트가 모르므로 오프체인에서 계산한 금액을
 * 그대로 넘긴다({@code claimGameReward}). 그래서 확정 응답도
 * {@link RewardOutcome#confirmedTokens(long)} 이다 — {@code confirmed(int)} 를 쓰면 2 를 곱해
 * 금액이 두 배가 된다.
 *
 * <p>여기서 던지는 예외는 {@code GameService.settle} 이 받아 로그만 남긴다. <b>보상이 막혔다고
 * 채점을 되돌리지 않는다.</b>
 */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
class BlockchainGameRewardAdapter implements GameRewardPort {

	private static final String ALREADY_REWARDED = "ALREADY_REWARDED";
	private static final String DAILY_CAP_EXCEEDED = "DAILY_CAP_EXCEEDED";

	private final CurrentUserQueryService currentUserQueryService;
	private final GameRewardService gameRewardService;
	private final GameRewardSubmissionService submissionService;

	BlockchainGameRewardAdapter(
			CurrentUserQueryService currentUserQueryService,
			GameRewardService gameRewardService,
			GameRewardSubmissionService submissionService
	) {
		this.currentUserQueryService = currentUserQueryService;
		this.gameRewardService = gameRewardService;
		this.submissionService = submissionService;
	}

	@Override
	public RewardOutcome grant(long claimId, long userId, int tokens) {
		CurrentUserResult user = currentUserQueryService.findActiveUser(userId);
		if (user.walletAddress() == null) {
			// 보낼 곳이 없다. 요청 자체를 만들지 않는다 - 나중에 지갑이 붙어도 이 판은 소급하지 않는다
			return RewardOutcome.walletNotLinked();
		}

		GameRewardResult request = gameRewardService.request(claimId, user.walletAddress(), tokens);
		if (request.status() != BlockchainRequestStatus.REQUESTED) {
			return mapStoredStatus(request.status(), request.errorCode(), tokens);
		}

		try {
			GameRewardSubmission submission = submissionService.submit(request.requestId());
			return mapStoredStatus(submission.status(), submission.errorCode(), tokens);
		} catch (BlockchainSubmissionStateException exception) {
			/* 다른 스레드가 먼저 제출해 상태가 넘어간 경우다. 다시 읽어서 확정된 상태면 그것을 쓰고,
			   여전히 REQUESTED 면 우리가 모르는 이유이므로 숨기지 않는다 */
			GameRewardResult current = gameRewardService.request(claimId, user.walletAddress(), tokens);
			if (current.status() == BlockchainRequestStatus.REQUESTED) {
				throw exception;
			}
			return mapStoredStatus(current.status(), current.errorCode(), tokens);
		}
	}

	private static RewardOutcome mapStoredStatus(
			BlockchainRequestStatus status,
			String errorCode,
			int tokens
	) {
		return switch (status) {
			case REQUESTED, SUBMITTING, SUBMITTED, CONFIRMING -> RewardOutcome.pending();
			case CONFIRMED -> RewardOutcome.confirmedTokens(tokens);
			case UNKNOWN -> RewardOutcome.unknown();
			case REJECTED -> mapRejected(errorCode, tokens);
			case VOIDED -> RewardOutcome.failed();
		};
	}

	private static RewardOutcome mapRejected(String errorCode, int tokens) {
		if (ALREADY_REWARDED.equals(errorCode)) {
			// 컨트랙트가 같은 setId 의 과거 지급을 보장하는 충돌이다. 성공과 같은 의미로 읽는다
			return RewardOutcome.confirmedTokens(tokens);
		}
		if (DAILY_CAP_EXCEEDED.equals(errorCode)) {
			// 하루 100 T 는 투표 보상과 합산이다. 실패가 아니라 정책이므로 따로 구분한다
			return RewardOutcome.dailyCapExceeded();
		}
		return RewardOutcome.failed();
	}
}
