package com.ssafy.aicc.evaluation.game;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.application.ArtworkSummary;
import com.ssafy.aicc.evaluation.application.ArtworkSummaryLookup;
import com.ssafy.aicc.evaluation.application.RewardEligibilityPort;
import com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome;
import com.ssafy.aicc.evaluation.error.EvaluationErrorCode;

/**
 * 안목 게임 한 판을 굴린다. SC-09 · SC-10
 *
 * <p><b>채점은 서버가 한다.</b> 정답을 내려주고 화면에서 맞춰 보게 하면 개발자 도구로 다 보인다.
 * 그래서 문제를 낼 때와 채점할 때가 나뉘어 있고, 정답은 판(세션) 안에만 있다.
 *
 * <p><b>커서도 서버가 쥔다.</b> 화면이 문항 번호를 보내면 답을 아는 문제로 되돌아가 토큰을 다시
 * 벌 수 있다. 채점이 끝나야 한 칸 움직인다.
 *
 * <p><b>진행 중인 투표의 결과를 맞히는 게임이 아니다.</b> 이미 쌓인 레이팅만 쓴다. 「지금 투표
 * 중인 쌍을 맞혀라」로 만들면 사람들이 제 취향이 아니라 남들이 고를 것 같은 쪽을 찍기 시작해
 * 레이팅 자체가 오염된다.
 */
@Service
public class GameService {

	private static final Logger log = LoggerFactory.getLogger(GameService.class);

	private final GameRatingCandidateSource ratingCandidates;
	private final GamePromptCandidateSource promptCandidates;
	private final GameSessionStore store;
	private final ArtworkSummaryLookup artworks;
	private final FinishedGamePort finishedGames;
	private final GameRewardPort rewards;
	private final RewardEligibilityPort rewardEligibility;
	private final Random random;

	/* 생성자가 둘이라 어느 쪽으로 만들지 표시해 둔다. 없으면 스프링이 기본 생성자를 찾다가 뜬다 */
	@Autowired
	public GameService(
			GameRatingCandidateSource ratingCandidates,
			GamePromptCandidateSource promptCandidates,
			GameSessionStore store,
			ArtworkSummaryLookup artworks,
			FinishedGamePort finishedGames,
			GameRewardPort rewards,
			RewardEligibilityPort rewardEligibility
	) {
		this(ratingCandidates, promptCandidates, store, artworks, finishedGames, rewards, rewardEligibility,
				new SecureRandom());
	}

	/** 테스트는 씨를 고정한 {@link Random} 을 넣어 같은 판을 다시 만든다. */
	GameService(
			GameRatingCandidateSource ratingCandidates,
			GamePromptCandidateSource promptCandidates,
			GameSessionStore store,
			ArtworkSummaryLookup artworks,
			FinishedGamePort finishedGames,
			GameRewardPort rewards,
			RewardEligibilityPort rewardEligibility,
			Random random
	) {
		this.ratingCandidates = ratingCandidates;
		this.promptCandidates = promptCandidates;
		this.store = store;
		this.artworks = artworks;
		this.finishedGames = finishedGames;
		this.rewards = rewards;
		this.rewardEligibility = rewardEligibility;
		this.random = random;
	}

	/**
	 * 판을 연다. 문제는 여기서 다 뽑아 세션에 넣어 둔다 — 낼 때마다 뽑으면 새로고침했을 때 답이
	 * 달라진다.
	 *
	 * <p><b>낼 문제가 없어도 오류가 아니다.</b> {@code total 0} 을 준다. 화면이 그걸 보고
	 * 「아직 낼 문제가 없습니다」를 그리게 돼 있다 — 여기서 409 를 던지면 같은 자리에 빨간 오류가
	 * 뜬다. 작품이 모자란 것은 고장이 아니라 상태다.
	 *
	 * <p>빈 판은 저장하지 않는다. 화면은 {@code total} 이 0 이면 문제를 물어보지 않는다.
	 */
	public GameStartResult start(GameKind kind, long userId) {
		List<GameQuizItem> items = switch (kind) {
			case RATING -> RatingQuizDrawer.draw(ratingCandidates.candidates(userId), random);
			case PROMPT -> PromptQuizDrawer.draw(promptCandidates.candidates(userId), random);
		};
		String gameId = UUID.randomUUID().toString();
		if (items.isEmpty()) {
			return new GameStartResult(gameId, 0);
		}

		GameSessionState state = GameSessionState.start(gameId, kind, userId, items);
		store.save(state);
		return new GameStartResult(state.gameId(), state.total());
	}

	/**
	 * 지금 낼 문제. <b>같은 커서를 다시 물으면 같은 문제가 온다</b> — 화면이 새로고침돼도 방금 보던
	 * 문제 그대로여야 한다.
	 */
	public GameQuizView quiz(GameKind kind, String gameId, long userId) {
		GameSessionState state = load(kind, gameId, userId);
		GameQuizItem item = state.current();
		if (item == null) {
			throw new BusinessException(EvaluationErrorCode.GAME_SET_COMPLETED);
		}

		Map<Long, ArtworkSummary> found = artworks.findByIds(item.choiceIds());
		List<ArtworkSummary> choices = new ArrayList<>();
		for (Long id : item.choiceIds()) {
			ArtworkSummary summary = found.get(id);
			if (summary == null) {
				/* 판을 여는 사이에 작품이 내려갔다. 그림 없는 보기를 보여주느니 판을 닫는다 —
				   답이 사라진 문제는 채점해도 뜻이 없다 */
				store.remove(gameId);
				throw new BusinessException(EvaluationErrorCode.GAME_SOURCE_UNAVAILABLE);
			}
			choices.add(summary);
		}

		return new GameQuizView(
				quizIdOf(state),
				state.cursor() + 1,
				state.total(),
				item.difficulty(),
				item.reward(),
				choices,
				item.prompt(),
				List.of());
	}

	/**
	 * 답을 채점하고 한 칸 나아간다.
	 *
	 * @param pickedArtworkId 고른 작품. 보기에 없는 값이면 400
	 */
	public GameAnswerResult answer(GameKind kind, String gameId, long userId, long pickedArtworkId) {
		GameSessionState state = load(kind, gameId, userId);
		GameQuizItem item = state.current();
		if (item == null) {
			throw new BusinessException(EvaluationErrorCode.GAME_SET_COMPLETED);
		}
		if (!item.choiceIds().contains(pickedArtworkId)) {
			throw new BusinessException(EvaluationErrorCode.INVALID_PAIR_SELECTION);
		}

		boolean correct = item.isCorrect(pickedArtworkId);
		int earned = correct ? item.reward() : 0;
		GameSessionState next = state.advance(correct, earned);

		/* 전체 정답률은 사람을 가리지 않고 쌓는다. 방금 것까지 센 뒤에 읽는다 */
		store.recordAnswer(item.answerArtworkId(), correct);
		double accuracy = store.accuracyOf(item.answerArtworkId()).orElse(correct ? 1.0 : 0.0);

		RewardOutcome reward = null;
		if (next.finished()) {
			reward = settle(next);
			/* 끝난 판은 바로 치운다. 남겨 두면 「이어하기」가 끝난 판을 다시 열어
			   GAME_SET_COMPLETED 만 받는다 */
			store.remove(gameId);
		} else {
			store.save(next);
		}

		return new GameAnswerResult(
				correct,
				item.answerArtworkId(),
				item.ratingPoints(),
				item.gapPoints(),
				kind == GameKind.PROMPT ? item.clues() : List.of(),
				accuracy,
				earned,
				next.streak(),
				next.correct(),
				next.earned(),
				next.total(),
				next.finished(),
				reward);
	}

	/**
	 * 판이 끝났다. 한 줄 남기고 보상을 요청한다.
	 *
	 * <p><b>문제마다가 아니라 판마다 한 번이다.</b> {@code CrewToken.claimGameReward} 가
	 * {@code setId} 당 1회라 문제마다 부를 수 없다. 화면 주석에 「문제마다 바로 적립」이라고
	 * 적혀 있지만 잔액이 실제로 움직이는 시점은 여기다.
	 *
	 * <p><b>여기서 터져도 채점은 되돌리지 않는다.</b> 답은 이미 맞았고 성적도 났다. 보상 길이
	 * 막혔다고 「틀렸습니다」를 보여줄 이유가 없다. 남는 것은 로그다.
	 */
	private RewardOutcome settle(GameSessionState finished) {
		if (finished.earned() <= 0) {
			// 한 문제도 못 맞혔다. 기록도 청구도 할 것이 없다 — 지급할 토큰이 0 인 정상 결과다
			return new RewardOutcome(0L, 0L, null);
		}
		try {
			long claimId = finishedGames.record(finished);
			// 보상 차단(REWARD_BLOCKED)은 게임에도 적용한다(결정 #33). 청구 번호는 남기되 보내지 않고 보류로 닫는다 —
			// 제재가 풀려도 이 청구는 자동으로 나가지 않는다
			RewardOutcome outcome;
			if (rewardEligibility.isRewardBlocked(finished.userId())) {
				rewards.withheld(claimId);
				outcome = RewardOutcome.sanctioned();
			} else {
				outcome = rewards.grant(claimId, finished.userId(), finished.earned());
			}
			if (outcome.withheldReason() != null) {
				log.info("게임 보상 보류 gameId={} claimId={} 사유={}",
						finished.gameId(), claimId, outcome.withheldReason());
			}
			return outcome;
		} catch (RuntimeException e) {
			log.warn("게임 보상을 처리하지 못했다. 채점은 그대로 둔다 gameId={}", finished.gameId(), e);
			return RewardOutcome.unknown();
		}
	}

	private GameSessionState load(GameKind kind, String gameId, long userId) {
		GameSessionState state = store.find(gameId)
				.orElseThrow(() -> new BusinessException(EvaluationErrorCode.GAME_SET_EXPIRED));
		if (state.userId() != userId) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN);
		}
		if (state.kind() != kind) {
			// `/game/prompt/{레이팅 판}/quiz` 같은 요청. 없는 판으로 본다
			throw new BusinessException(EvaluationErrorCode.GAME_SET_EXPIRED);
		}
		return state;
	}

	private static String quizIdOf(GameSessionState state) {
		return state.gameId() + "-" + state.cursor();
	}
}
