package com.ssafy.aicc.evaluation.application;

import java.time.Clock;
import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.domain.Vote;
import com.ssafy.aicc.evaluation.error.EvaluationErrorCode;
import com.ssafy.aicc.evaluation.repository.VoteRepository;
import com.ssafy.aicc.evaluation.session.IssuedPair;
import com.ssafy.aicc.evaluation.session.PairIdGenerator;
import com.ssafy.aicc.evaluation.session.PlaySessionState;
import com.ssafy.aicc.evaluation.session.PlaySessionStatus;
import com.ssafy.aicc.evaluation.session.PlaySessionStore;
import com.ssafy.aicc.evaluation.session.PlaySessionStore.StoredPair;
import com.ssafy.aicc.evaluation.application.VotePickTransaction.SessionProgress;

/**
 * 두 작품 중 하나를 고른 선택을 받아 저장한다. 실제 Vote가 DB에 들어가는 유일한 지점이다.
 *
 * <p>순서는 Redis 검증 → DB 트랜잭션 → Redis 소비다. DB를 먼저 쓰는 이유는 Redis를 먼저 소비하면
 * DB 저장이 실패했을 때 사용자가 다시 시도할 방법이 없기 때문이다. 반대로 DB 저장 뒤 소비가 실패하면
 * 재요청이 {@code pair_token_hash} unique에 걸려 같은 결과로 흡수된다.
 *
 * <p>이 클래스에 {@code @Transactional}을 붙이지 않는다. 재전송 분기가 롤백된 트랜잭션 밖에서
 * 새로 읽어야 하기 때문이다. identity 모듈의 Service/Transaction 분리와 같은 이유다.
 */
@Service
public class VotePickService {

	private final PlaySessionStore sessionStore;
	private final VotePickTransaction pickTransaction;
	private final VoteRepository voteRepository;
	private final Clock clock;

	public VotePickService(
			PlaySessionStore sessionStore,
			VotePickTransaction pickTransaction,
			VoteRepository voteRepository,
			Clock clock
	) {
		this.sessionStore = sessionStore;
		this.pickTransaction = pickTransaction;
		this.voteRepository = voteRepository;
		this.clock = clock;
	}

	public VotePickResult pick(VotePickCommand command) {
		PlaySessionState session = requireActiveSession(command);
		Optional<StoredPair> stored = sessionStore.findPair(command.pairId());
		if (stored.isEmpty()) {
			return resubmitted(command, session);
		}

		StoredPair storedPair = stored.get();
		if (!storedPair.belongsTo(command.sessionId())) {
			throw new BusinessException(EvaluationErrorCode.INVALID_PAIR_SELECTION);
		}
		IssuedPair pair = storedPair.pair();
		if (!pair.contains(command.winnerArtworkId())) {
			throw new BusinessException(EvaluationErrorCode.INVALID_PAIR_SELECTION);
		}

		VotePickResult result;
		try {
			result = pickTransaction.record(
					session, pair, command.winnerArtworkId(), command.elapsedMs(), clock.instant());
		} catch (DataIntegrityViolationException conflict) {
			// pair_token_hash unique 위반이면 앞선 요청이 이미 저장한 것이다. 그 외 제약 위반은 그대로 올린다.
			return findExistingVote(command.pairId())
					.map(vote -> respondToResubmission(vote, command, session))
					.orElseThrow(() -> conflict);
		}
		sessionStore.consume(command.sessionId(), command.pairId());
		return result;
	}

	private PlaySessionState requireActiveSession(VotePickCommand command) {
		PlaySessionState session = sessionStore.find(command.sessionId())
				.orElseThrow(() -> new BusinessException(EvaluationErrorCode.VOTE_SESSION_EXPIRED));
		if (session.userId() != command.voterId()) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN);
		}
		if (session.status() == PlaySessionStatus.COMPLETED) {
			throw new BusinessException(EvaluationErrorCode.VOTE_SESSION_COMPLETED);
		}
		return session;
	}

	/** Redis에 Pair가 없다. 이미 저장된 투표가 있으면 같은 결과를, 없으면 만료로 처리한다. */
	private VotePickResult resubmitted(VotePickCommand command, PlaySessionState session) {
		return findExistingVote(command.pairId())
				.map(vote -> respondToResubmission(vote, command, session))
				.orElseThrow(() -> new BusinessException(EvaluationErrorCode.PAIR_EXPIRED));
	}

	private VotePickResult respondToResubmission(Vote vote, VotePickCommand command, PlaySessionState session) {
		// Redis Pair가 이미 소비돼 사라졌어도 소유 세션은 대조해야 한다. 다른 세션의 Pair를 재전송하면
		// Pair가 남아 있을 때와 같은 오류를 내야 한다(api.md 2.5).
		SessionProgress progress = pickTransaction.sessionProgress(session.sessionId())
				.filter(found -> found.playSessionId().equals(vote.getPlaySessionId()))
				.orElseThrow(() -> new BusinessException(EvaluationErrorCode.INVALID_PAIR_SELECTION));
		if (!vote.getVoterId().equals(command.voterId())
				|| !vote.getSelectedArtworkId().equals(command.winnerArtworkId())) {
			throw new BusinessException(EvaluationErrorCode.PAIR_ALREADY_ANSWERED);
		}
		// Redis의 donePairs는 소비 실패로 뒤처질 수 있으므로 DB 값을 쓴다.
		return VotePickResult.alreadyRecorded(vote.getId(), progress.completedPairs());
	}

	private Optional<Vote> findExistingVote(String pairId) {
		return voteRepository.findByPairTokenHash(PairIdGenerator.hash(pairId));
	}
}
