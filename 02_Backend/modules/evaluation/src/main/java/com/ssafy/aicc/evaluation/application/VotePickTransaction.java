package com.ssafy.aicc.evaluation.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.evaluation.domain.ArtworkRating;
import com.ssafy.aicc.evaluation.domain.PlaySession;
import com.ssafy.aicc.evaluation.domain.PlaySessionProgress;
import com.ssafy.aicc.evaluation.domain.RatingHistory;
import com.ssafy.aicc.evaluation.domain.RatingOutcome;
import com.ssafy.aicc.evaluation.domain.Vote;
import com.ssafy.aicc.evaluation.error.EvaluationErrorCode;
import com.ssafy.aicc.evaluation.rating.MatchOutcome;
import com.ssafy.aicc.evaluation.rating.RatingCalculator;
import com.ssafy.aicc.evaluation.repository.ArtworkRatingRepository;
import com.ssafy.aicc.evaluation.repository.PlaySessionRepository;
import com.ssafy.aicc.evaluation.repository.RatingHistoryRepository;
import com.ssafy.aicc.evaluation.repository.VoteRepository;
import com.ssafy.aicc.evaluation.session.IssuedPair;
import com.ssafy.aicc.evaluation.session.PairIdGenerator;
import com.ssafy.aicc.evaluation.session.PlaySessionState;

/**
 * 투표 한 건과 그로 인한 Rating 변화를 한 트랜잭션에 저장한다.
 *
 * <p>잠금 순서는 항상 세션 행 → `artwork_ratings` 두 행(artwork_id 오름차순)이다. 이 순서를 지키면
 * 같은 세션의 동시 pick과 같은 작품 쌍의 동시 pick이 모두 교착 없이 직렬화된다.
 *
 * <p>{@code pair_token_hash} unique 위반은 잡지 않고 던진다. 호출한 서비스가 재전송으로 해석한다.
 */
@Component
class VotePickTransaction {

	private final PlaySessionRepository playSessionRepository;
	private final VoteRepository voteRepository;
	private final ArtworkRatingRepository artworkRatingRepository;
	private final RatingHistoryRepository ratingHistoryRepository;
	private final RatingCalculator ratingCalculator;

	VotePickTransaction(
			PlaySessionRepository playSessionRepository,
			VoteRepository voteRepository,
			ArtworkRatingRepository artworkRatingRepository,
			RatingHistoryRepository ratingHistoryRepository,
			RatingCalculator ratingCalculator
	) {
		this.playSessionRepository = playSessionRepository;
		this.voteRepository = voteRepository;
		this.artworkRatingRepository = artworkRatingRepository;
		this.ratingHistoryRepository = ratingHistoryRepository;
		this.ratingCalculator = ratingCalculator;
	}

	@Transactional
	VotePickResult record(PlaySessionState session, IssuedPair pair, long winnerArtworkId, Integer elapsedMs, Instant now) {
		PlaySession dbSession = lockOrCreateSession(session, now);
		if (dbSession.getStatus() == PlaySessionProgress.COMPLETED) {
			throw new BusinessException(EvaluationErrorCode.VOTE_SESSION_COMPLETED);
		}

		long loserArtworkId = pair.leftArtworkId() == winnerArtworkId ? pair.rightArtworkId() : pair.leftArtworkId();
		Map<Long, ArtworkRating> ratings = lockRatings(winnerArtworkId, loserArtworkId, now);
		ArtworkRating winnerRating = ratings.get(winnerArtworkId);
		ArtworkRating loserRating = ratings.get(loserArtworkId);

		long processingSequence = voteRepository.nextProcessingSequence();
		MatchOutcome outcome = ratingCalculator.apply(winnerRating.toState(), loserRating.toState());

		Vote vote = voteRepository.saveAndFlush(Vote.selected(
				dbSession.getId(),
				session.userId(),
				session.styleTagId(),
				pair.leftArtworkId(),
				pair.rightArtworkId(),
				winnerArtworkId,
				PairIdGenerator.hash(pair.pairId()),
				processingSequence,
				elapsedMs,
				pair.goldStandard(),
				now
		));

		winnerRating.applyWin(outcome.winner(), outcome.algorithmVersion(), now);
		loserRating.applyLoss(outcome.loser(), outcome.algorithmVersion(), now);
		ratingHistoryRepository.save(RatingHistory.of(vote.getId(), winnerArtworkId, outcome.winner(),
				RatingOutcome.WIN, outcome.algorithmVersion(), processingSequence, now));
		ratingHistoryRepository.save(RatingHistory.of(vote.getId(), loserArtworkId, outcome.loser(),
				RatingOutcome.LOSS, outcome.algorithmVersion(), processingSequence, now));

		dbSession.recordPick(now);
		playSessionRepository.flush();

		return VotePickResult.recorded(
				vote.getId(),
				dbSession.getCompletedPairs(),
				RatingChange.of(winnerArtworkId, RatingOutcome.WIN, outcome.winner()),
				RatingChange.of(loserArtworkId, RatingOutcome.LOSS, outcome.loser())
		);
	}

	/** 세션 행의 ID와 완료 수. 재전송 응답이 소유 세션을 대조하고 donePairs를 채우는 데 쓴다. */
	@Transactional(readOnly = true)
	Optional<SessionProgress> sessionProgress(String sessionKey) {
		return playSessionRepository.findBySessionKey(sessionKey)
				.map(session -> new SessionProgress(session.getId(), session.getCompletedPairs()));
	}

	/** 영속된 세션의 식별자와 진행 수. */
	record SessionProgress(Long playSessionId, int completedPairs) {
	}

	private PlaySession lockOrCreateSession(PlaySessionState session, Instant now) {
		playSessionRepository.insertIfAbsent(
				session.sessionId(),
				session.userId(),
				session.styleTagId(),
				session.mode().name(),
				session.targetPairs(),
				session.startedAt(),
				now
		);
		return playSessionRepository.lockBySessionKey(session.sessionId())
				.orElseThrow(() -> new IllegalStateException("play session row disappeared: " + session.sessionId()));
	}

	private Map<Long, ArtworkRating> lockRatings(long winnerArtworkId, long loserArtworkId, Instant now) {
		List<Long> ordered = new ArrayList<>(List.of(winnerArtworkId, loserArtworkId));
		ordered.sort(Long::compareTo);
		for (Long artworkId : ordered) {
			artworkRatingRepository.insertIfAbsent(
					artworkId, ratingCalculator.initialRatingMilli(), ratingCalculator.algorithmVersion(), now);
		}
		Map<Long, ArtworkRating> byArtworkId = new HashMap<>();
		for (ArtworkRating rating : artworkRatingRepository.lockAllByArtworkIds(ordered)) {
			byArtworkId.put(rating.getArtworkId(), rating);
		}
		if (byArtworkId.size() != ordered.size()) {
			throw new IllegalStateException("artwork rating rows are missing after insert: " + ordered);
		}
		return byArtworkId;
	}
}
