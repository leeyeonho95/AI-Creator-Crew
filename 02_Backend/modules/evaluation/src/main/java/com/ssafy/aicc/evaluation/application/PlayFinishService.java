package com.ssafy.aicc.evaluation.application;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.application.PlayFinishResult.PickedArtwork;
import com.ssafy.aicc.evaluation.application.PlayFinishTransaction.CompletionOutcome;
import com.ssafy.aicc.evaluation.application.PlayFinishTransaction.FinishedSession;
import com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome;
import com.ssafy.aicc.evaluation.domain.ArtworkRating;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;
import com.ssafy.aicc.evaluation.repository.ArtworkRatingRepository;
import com.ssafy.aicc.evaluation.session.PlaySessionStore;

/**
 * 세션을 완료하고 결과를 만든다(api.md 2.6). 멱등이다. 같은 세션에 두 번 요청해도 보상은 한 번만 청구되고,
 * 두 번째 요청은 저장된 결과를 다시 만들어 돌려준다.
 *
 * <p>{@code @Transactional}을 붙이지 않는다. 보상 포트 호출과 Redis 정리는 DB 커밋 뒤라야 하기 때문이다.
 */
@Service
public class PlayFinishService {

	private final PlaySessionGuard guard;
	private final PlaySessionStore store;
	private final PlayFinishTransaction transaction;
	private final ArtworkSummaryLookup summaryLookup;
	private final ArtworkRatingRepository ratingRepository;
	private final RewardPort rewardPort;
	private final RewardEligibilityPort rewardEligibility;
	private final Clock clock;

	public PlayFinishService(
			PlaySessionGuard guard,
			PlaySessionStore store,
			PlayFinishTransaction transaction,
			ArtworkSummaryLookup summaryLookup,
			ArtworkRatingRepository ratingRepository,
			RewardPort rewardPort,
			RewardEligibilityPort rewardEligibility,
			Clock clock
	) {
		this.guard = guard;
		this.store = store;
		this.transaction = transaction;
		this.summaryLookup = summaryLookup;
		this.ratingRepository = ratingRepository;
		this.rewardPort = rewardPort;
		this.rewardEligibility = rewardEligibility;
		this.clock = clock;
	}

	public PlayFinishResult finish(String sessionId, long userId) {
		Optional<FinishedSession> stored = transaction.find(sessionId);
		if (stored.isEmpty()) {
			// pick이 한 번도 없었던 세션이다. DB 행이 없으니 소유자 확인은 Redis로만 할 수 있다.
			guard.requireOwned(sessionId, userId);
			store.complete(sessionId);
			return PlayFinishResult.empty();
		}
		if (stored.get().userId() != userId) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN);
		}

		CompletionOutcome outcome = transaction.complete(sessionId, clock.instant());
		FinishedSession session = outcome.session();
		// 최초 완료는 보상을 요청하고, 반복 완료는 같은 claimId의 저장 상태를 읽는다.
		// RewardPort의 멱등성과 제출 잠금이 listener 중복 호출을 차단한다.
		// 제재는 앞으로를 막는 것이다. 이미 저장된 투표와 레이팅은 그대로 두고 지급만 멈춘다 -
		// 온체인 청구를 아예 보내지 않으므로 claimId 는 쓰이지 않은 채 남는다.
		RewardOutcome reward;
		if (rewardEligibility.isRewardBlocked(session.userId())) {
			rewardPort.withheld(session.rewardClaimId());
			reward = RewardOutcome.sanctioned();
		} else {
			reward = rewardPort.requestSessionReward(
					session.rewardClaimId(), session.userId(), session.completedPairs());
		}
		store.complete(sessionId);

		return new PlayFinishResult(
				session.completedPairs(),
				reward.tokensEarned(),
				reward.tokenBalance(),
				reward.withheldReason(),
				picked(session.id()));
	}

	/** 고른 작품을 투표한 순서대로. 이 시점에 창작자와 Rating을 처음 공개한다(VOT-12). */
	private List<PickedArtwork> picked(long playSessionId) {
		List<Long> artworkIds = transaction.selectedArtworkIds(playSessionId);
		if (artworkIds.isEmpty()) {
			return List.of();
		}
		Map<Long, ArtworkSummary> summaries = summaryLookup.findByIds(artworkIds);
		Map<Long, ArtworkRating> ratings = new HashMap<>();
		for (ArtworkRating rating : ratingRepository.findAllById(artworkIds)) {
			ratings.put(rating.getArtworkId(), rating);
		}

		List<PickedArtwork> picked = new ArrayList<>(artworkIds.size());
		for (Long artworkId : artworkIds) {
			ArtworkSummary summary = summaries.get(artworkId);
			if (summary == null) {
				// 투표 뒤에 숨겨지거나 내려간 작품. 결과 화면에서도 공개하지 않는다.
				continue;
			}
			ArtworkRating rating = ratings.get(artworkId);
			picked.add(new PickedArtwork(
					summary.artworkId(),
					summary.thumbUrl(),
					summary.width(),
					summary.height(),
					summary.creatorId(),
					summary.creatorNickname(),
					summary.creatorIsMentor(),
					rating == null ? null
							: RatingDisclosure.publicPoints(rating.getRatingMilli(), rating.getComparisonCount())));
		}
		return picked;
	}
}
