package com.ssafy.aicc.evaluation.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.application.BlockchainSubmissionStateException;
import com.ssafy.aicc.blockchain.application.SessionRewardResult;
import com.ssafy.aicc.blockchain.application.SessionRewardService;
import com.ssafy.aicc.blockchain.application.SessionRewardSubmission;
import com.ssafy.aicc.blockchain.application.SessionRewardSubmissionService;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.evaluation.application.RewardPort;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
class BlockchainRewardAdapter implements RewardPort {

	private static final String ALREADY_REWARDED = "ALREADY_REWARDED";
	private static final String DAILY_CAP_EXCEEDED = "DAILY_CAP_EXCEEDED";

	private final CurrentUserQueryService currentUserQueryService;
	private final SessionRewardService sessionRewardService;
	private final SessionRewardSubmissionService submissionService;

	BlockchainRewardAdapter(
			CurrentUserQueryService currentUserQueryService,
			SessionRewardService sessionRewardService,
			SessionRewardSubmissionService submissionService
	) {
		this.currentUserQueryService = currentUserQueryService;
		this.sessionRewardService = sessionRewardService;
		this.submissionService = submissionService;
	}

	@Override
	public RewardOutcome requestSessionReward(long claimId, long userId, int completedPairs) {
		CurrentUserResult user = currentUserQueryService.findActiveUser(userId);
		if (user.walletAddress() == null) {
			return RewardOutcome.walletNotLinked();
		}

		SessionRewardResult request = sessionRewardService.request(
				claimId, user.walletAddress(), completedPairs);
		if (request.status() != BlockchainRequestStatus.REQUESTED) {
			return mapStoredStatus(request.status(), request.errorCode(), completedPairs);
		}

		try {
			SessionRewardSubmission submission = submissionService.submit(request.requestId());
			return mapSubmission(submission, completedPairs);
		} catch (BlockchainSubmissionStateException exception) {
			SessionRewardResult current = sessionRewardService.request(
					claimId, user.walletAddress(), completedPairs);
			if (current.status() == BlockchainRequestStatus.REQUESTED) {
				throw exception;
			}
			return mapStoredStatus(current.status(), current.errorCode(), completedPairs);
		}
	}

	private static RewardOutcome mapSubmission(SessionRewardSubmission submission, int completedPairs) {
		if (submission.status() == BlockchainRequestStatus.REJECTED) {
			if (ALREADY_REWARDED.equals(submission.errorCode())) {
				return RewardOutcome.confirmed(completedPairs);
			}
			if (DAILY_CAP_EXCEEDED.equals(submission.errorCode())) {
				return RewardOutcome.dailyCapExceeded();
			}
			return RewardOutcome.failed();
		}
		return mapStoredStatus(submission.status(), submission.errorCode(), completedPairs);
	}

	private static RewardOutcome mapStoredStatus(
			BlockchainRequestStatus status,
			String errorCode,
			int completedPairs
	) {
		return switch (status) {
			case REQUESTED, SUBMITTING, SUBMITTED, CONFIRMING -> RewardOutcome.pending();
			case CONFIRMED -> RewardOutcome.confirmed(completedPairs);
			case UNKNOWN -> RewardOutcome.unknown();
			case REJECTED -> mapRejected(errorCode, completedPairs);
			case VOIDED -> RewardOutcome.failed();
		};
	}

	private static RewardOutcome mapRejected(String errorCode, int completedPairs) {
		if (ALREADY_REWARDED.equals(errorCode)) {
			return RewardOutcome.confirmed(completedPairs);
		}
		if (DAILY_CAP_EXCEEDED.equals(errorCode)) {
			return RewardOutcome.dailyCapExceeded();
		}
		return RewardOutcome.failed();
	}
}
