package com.ssafy.aicc.evaluation.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.evaluation.domain.PlaySession;
import com.ssafy.aicc.evaluation.domain.PlaySessionProgress;
import com.ssafy.aicc.evaluation.repository.PlaySessionRepository;
import com.ssafy.aicc.evaluation.repository.VoteRepository;

/**
 * `finish`의 DB 부분. {@link PlayFinishService}와 나눈 이유는 {@link VotePickService}와 같다.
 * 보상 포트 호출과 Redis 정리는 커밋 뒤에 해야 하므로 트랜잭션 밖이다.
 */
@Component
class PlayFinishTransaction {

	private final PlaySessionRepository playSessionRepository;
	private final VoteRepository voteRepository;
	private final RewardClaimIdGenerator rewardClaimIdGenerator;

	PlayFinishTransaction(
			PlaySessionRepository playSessionRepository,
			VoteRepository voteRepository,
			RewardClaimIdGenerator rewardClaimIdGenerator
	) {
		this.playSessionRepository = playSessionRepository;
		this.voteRepository = voteRepository;
		this.rewardClaimIdGenerator = rewardClaimIdGenerator;
	}

	@Transactional(readOnly = true)
	Optional<FinishedSession> find(String sessionKey) {
		return playSessionRepository.findBySessionKey(sessionKey).map(FinishedSession::of);
	}

	/**
	 * 세션을 완료하고 보상 멱등키를 발급한다. 이미 완료된 세션이면 발급하지 않고 저장된 키를 그대로 돌려준다.
	 * 같은 세션에 완료 요청이 두 번 와도 보상은 한 번만 청구된다.
	 */
	@Transactional
	CompletionOutcome complete(String sessionKey, Instant now) {
		PlaySession session = playSessionRepository.lockBySessionKey(sessionKey)
				.orElseThrow(() -> new IllegalStateException("play session row disappeared: " + sessionKey));
		if (session.getStatus() == PlaySessionProgress.COMPLETED) {
			return new CompletionOutcome(FinishedSession.of(session), false);
		}
		session.complete(rewardClaimIdGenerator.next(), now);
		return new CompletionOutcome(FinishedSession.of(session), true);
	}

	@Transactional(readOnly = true)
	List<Long> selectedArtworkIds(long playSessionId) {
		return voteRepository.findSelectedArtworkIds(playSessionId);
	}

	/** 영속된 세션의 값 복사본. 트랜잭션 밖에서 읽으므로 Entity를 내보내지 않는다. */
	record FinishedSession(long id, long userId, int completedPairs, Long rewardClaimId, boolean completed) {

		static FinishedSession of(PlaySession session) {
			return new FinishedSession(
					session.getId(),
					session.getUserId(),
					session.getCompletedPairs(),
					session.getRewardClaimId(),
					session.getStatus() == PlaySessionProgress.COMPLETED);
		}
	}

	/** @param firstCompletion 이번 요청이 세션을 최초로 완료시켰으면 true */
	record CompletionOutcome(FinishedSession session, boolean firstCompletion) {
	}
}
