package com.ssafy.aicc.evaluation.game;

import static com.ssafy.aicc.evaluation.game.GameTestFixtures.idsOf;
import static com.ssafy.aicc.evaluation.game.GameTestFixtures.lookup;
import static com.ssafy.aicc.evaluation.game.GameTestFixtures.missing;
import static com.ssafy.aicc.evaluation.game.GameTestFixtures.prompted;
import static com.ssafy.aicc.evaluation.game.GameTestFixtures.rated;
import static com.ssafy.aicc.evaluation.game.GameTestFixtures.wideStyle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.evaluation.application.ArtworkSummaryLookup;

/**
 * 안목 게임. 지켜야 할 것이 셋이다 — 정답을 미리 흘리지 않는다, 커서를 서버가 쥔다,
 * 남의 판을 건드리지 못한다.
 */
class GameServiceTest {

	private static final long ME = 7L;
	private static final long OTHER = 8L;

	private final FakeGameSessionStore store = new FakeGameSessionStore();
	private final FakeRewardLedger ledger = new FakeRewardLedger();
	/** 보상이 차단된 사용자 */
	private final java.util.Set<Long> blocked = new java.util.HashSet<>();

	private GameService service(
			List<GameRatingCandidate> ratings,
			List<GamePromptCandidate> prompts,
			ArtworkSummaryLookup artworks
	) {
		return new GameService(
				excluded -> ratings, excluded -> prompts, store, artworks, ledger, ledger, blocked::contains, new Random(1));
	}

	private GameService ratingService(List<GameRatingCandidate> ratings) {
		return service(ratings, List.of(), lookup());
	}

	/** 같은 화풍 넷. 오답 셋을 채울 수 있는 최소 구성이다. */
	private List<GamePromptCandidate> fourPrompts() {
		return List.of(
				prompted(1, 1, "골목의 빛", "골목", "빛"),
				prompted(2, 1, "지문 둘", "밤"),
				prompted(3, 1, "지문 셋", "비"),
				prompted(4, 1, "지문 넷", "눈"));
	}

	/* ── 문제 만들기 ──────────────────────────────────────── */

	@Test
	void 레이팅_차이로_난이도가_갈린다() {
		// 1000 대 1700 은 700 점 차 — 쉬움
		GameService service = ratingService(List.of(rated(1, 1, 1000), rated(2, 1, 1700)));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		GameQuizView quiz = service.quiz(GameKind.RATING, gameId, ME);

		assertThat(quiz.difficulty()).isEqualTo(GameDifficulty.EASY);
		assertThat(quiz.reward()).isEqualTo(2);
	}

	@Test
	void 차이가_작을수록_어렵고_많이_준다() {
		assertThat(GameDifficulty.fromGapPoints(600)).isEqualTo(GameDifficulty.EASY);
		assertThat(GameDifficulty.fromGapPoints(599)).isEqualTo(GameDifficulty.NORMAL);
		assertThat(GameDifficulty.fromGapPoints(200)).isEqualTo(GameDifficulty.NORMAL);
		assertThat(GameDifficulty.fromGapPoints(199)).isEqualTo(GameDifficulty.HARD);
		assertThat(GameDifficulty.HARD.reward()).isGreaterThan(GameDifficulty.EASY.reward());
	}

	@Test
	void 한_작품은_판에_한_번만_나온다() {
		List<GameQuizItem> items = RatingQuizDrawer.draw(wideStyle(1L, 1L, 30), new Random(1));

		List<Long> ids = idsOf(items);
		assertThat(items).isNotEmpty();
		assertThat(new HashSet<>(ids)).hasSameSizeAs(ids);
	}

	@Test
	void 짝은_같은_화풍_안에서만_짓는다() {
		// 화풍 1 은 촘촘하고 화풍 2 는 id 가 100 부터다. 섞이면 두 무리가 한 쌍에 들어온다
		List<GameRatingCandidate> pool = new ArrayList<>(wideStyle(1L, 1L, 10));
		pool.addAll(wideStyle(2L, 100L, 10));

		for (GameQuizItem item : RatingQuizDrawer.draw(pool, new Random(3))) {
			Set<Long> styles = new HashSet<>();
			for (Long id : item.choiceIds()) {
				styles.add(id >= 100L ? 2L : 1L);
			}
			assertThat(styles).hasSize(1);
		}
	}

	@Test
	void 낼_문제가_없으면_오류가_아니라_빈_판이다() {
		// 작품이 모자란 것은 고장이 아니라 상태다. 화면은 total 0 을 보고 빈 화면을 그린다
		GameService service = ratingService(List.of());

		GameStartResult result = service.start(GameKind.RATING, ME);

		assertThat(result.total()).isZero();
		assertThat(store.has(result.gameId())).isFalse();
	}

	@Test
	void 프롬프트_보기는_넷이다() {
		List<GameQuizItem> items = PromptQuizDrawer.draw(fourPrompts(), new Random(1));

		assertThat(items).isNotEmpty();
		assertThat(items.get(0).choiceIds()).hasSize(4);
	}

	/* ── 정답을 미리 흘리지 않는다 ────────────────────────── */

	@Test
	void 문제를_낼_때는_단서를_안_준다() {
		GameService service = service(List.of(), fourPrompts(), lookup());
		String gameId = service.start(GameKind.PROMPT, ME).gameId();

		assertThat(service.quiz(GameKind.PROMPT, gameId, ME).clues()).isEmpty();
	}

	@Test
	void 단서는_채점한_뒤에_나온다() {
		GameService service = service(List.of(), fourPrompts(), lookup());
		String gameId = service.start(GameKind.PROMPT, ME).gameId();
		GameQuizView quiz = service.quiz(GameKind.PROMPT, gameId, ME);

		GameAnswerResult result = service.answer(GameKind.PROMPT, gameId, ME, quiz.choices().get(0).artworkId());

		assertThat(result.clues()).isNotEmpty();
	}

	/* ── 커서는 서버가 쥔다 ───────────────────────────────── */

	@Test
	void 같은_문제를_다시_물으면_같은_문제가_온다() {
		GameService service = ratingService(wideStyle(1L, 1L, 20));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		GameQuizView first = service.quiz(GameKind.RATING, gameId, ME);
		GameQuizView again = service.quiz(GameKind.RATING, gameId, ME);

		assertThat(again.quizId()).isEqualTo(first.quizId());
		assertThat(again.choices()).isEqualTo(first.choices());
	}

	@Test
	void 채점해야_다음_문제로_넘어간다() {
		GameService service = ratingService(wideStyle(1L, 1L, 20));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		GameQuizView first = service.quiz(GameKind.RATING, gameId, ME);
		service.answer(GameKind.RATING, gameId, ME, first.choices().get(0).artworkId());
		GameQuizView second = service.quiz(GameKind.RATING, gameId, ME);

		assertThat(second.index()).isEqualTo(first.index() + 1);
		assertThat(second.quizId()).isNotEqualTo(first.quizId());
	}

	/* ── 채점 ─────────────────────────────────────────────── */

	@Test
	void 높은_쪽을_고르면_맞고_토큰이_붙는다() {
		GameService service = ratingService(List.of(rated(1, 1, 1000), rated(2, 1, 1700)));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		GameAnswerResult result = service.answer(GameKind.RATING, gameId, ME, 2L);

		assertThat(result.correct()).isTrue();
		assertThat(result.answerArtworkId()).isEqualTo(2L);
		assertThat(result.earned()).isEqualTo(2);
		assertThat(result.streak()).isEqualTo(1);
		assertThat(result.correctCount()).isEqualTo(1);
	}

	@Test
	void 실제_레이팅_둘을_같이_준다() {
		GameService service = ratingService(List.of(rated(1, 1, 1000), rated(2, 1, 1700)));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		GameAnswerResult result = service.answer(GameKind.RATING, gameId, ME, 2L);

		assertThat(result.ratings()).containsEntry(1L, 1000L).containsEntry(2L, 1700L);
		assertThat(result.gapPoints()).isEqualTo(700L);
	}

	@Test
	void 틀리면_연속_정답이_끊긴다() {
		GameService service = ratingService(List.of(rated(1, 1, 1000), rated(2, 1, 1700)));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		GameAnswerResult result = service.answer(GameKind.RATING, gameId, ME, 1L);

		assertThat(result.correct()).isFalse();
		assertThat(result.streak()).isZero();
		assertThat(result.earned()).isZero();
	}

	@Test
	void 보기에_없는_작품은_못_고른다() {
		GameService service = ratingService(List.of(rated(1, 1, 1000), rated(2, 1, 1700)));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		assertThatThrownBy(() -> service.answer(GameKind.RATING, gameId, ME, 999L))
				.isInstanceOf(BusinessException.class);
	}

	@Test
	void 마지막_문제를_채점하면_판이_끝나고_치워진다() {
		GameService service = ratingService(List.of(rated(1, 1, 1000), rated(2, 1, 1700)));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		GameAnswerResult result = service.answer(GameKind.RATING, gameId, ME, 2L);

		assertThat(result.done()).isTrue();
		assertThat(result.total()).isEqualTo(1);
		assertThat(store.has(gameId)).isFalse();
	}

	/* ── 남의 판 ──────────────────────────────────────────── */

	@Test
	void 남의_판은_열지도_채점하지도_못한다() {
		GameService service = ratingService(wideStyle(1L, 1L, 20));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		assertThatThrownBy(() -> service.quiz(GameKind.RATING, gameId, OTHER))
				.isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> service.answer(GameKind.RATING, gameId, OTHER, 1L))
				.isInstanceOf(BusinessException.class);
	}

	@Test
	void 종류가_다르면_없는_판으로_본다() {
		GameService service = ratingService(wideStyle(1L, 1L, 20));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		assertThatThrownBy(() -> service.quiz(GameKind.PROMPT, gameId, ME))
				.isInstanceOf(BusinessException.class);
	}

	@Test
	void 없는_판은_만료로_본다() {
		GameService service = ratingService(wideStyle(1L, 1L, 20));

		assertThatThrownBy(() -> service.quiz(GameKind.RATING, "11111111-2222-3333-4444-555555555555", ME))
				.isInstanceOf(BusinessException.class);
	}

	/* ── 그림이 사라진 경우 ───────────────────────────────── */

	@Test
	void 보기의_그림이_내려갔으면_판을_닫는다() {
		GameService service = service(List.of(rated(1, 1, 1000), rated(2, 1, 1700)), List.of(), missing(2L));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		assertThatThrownBy(() -> service.quiz(GameKind.RATING, gameId, ME))
				.isInstanceOf(BusinessException.class);
		assertThat(store.has(gameId)).isFalse();
	}

	/* ── 보상 정산 ────────────────────────────────────────── */

	@Test
	void 판이_끝나야_보상을_청구한다() {
		// 문제 셋짜리 판. 두 번째까지는 청구가 없어야 한다
		GameService service = ratingService(wideStyle(1L, 1L, 20));
		String gameId = service.start(GameKind.RATING, ME).gameId();
		int total = store.find(gameId).orElseThrow().total();
		assertThat(total).isGreaterThan(1);

		GameAnswerResult first = service.answer(GameKind.RATING, gameId, ME, pickAnswer(gameId));
		assertThat(first.done()).isFalse();
		assertThat(ledger.grants).isEmpty();

		GameAnswerResult last = null;
		while (last == null || !last.done()) {
			last = service.answer(GameKind.RATING, gameId, ME, pickAnswer(gameId));
		}

		assertThat(ledger.grants).hasSize(1);
		assertThat(ledger.grants.get(0).tokens()).isEqualTo(last.totalEarned());
		assertThat(ledger.grants.get(0).userId()).isEqualTo(ME);
		// 채점 점수와 실제 지급은 따로 나간다. 끝나기 전 응답에는 지급 결과가 없다
		assertThat(first.reward()).isNull();
		assertThat(last.reward()).isNotNull();
	}

	/** 보상 차단(REWARD_BLOCKED)은 게임에도 적용한다(결정 #33). 청구 번호는 남기되 보내지 않고 보류로 닫는다 */
	@Test
	void 보상이_차단된_사용자는_점수는_받되_토큰은_보류된다() {
		blocked.add(ME);
		GameService service = ratingService(List.of(rated(1, 1, 1000), rated(2, 1, 1700)));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		GameAnswerResult result = service.answer(GameKind.RATING, gameId, ME, 2L);

		assertThat(result.done()).isTrue();
		assertThat(result.totalEarned()).isEqualTo(2);
		assertThat(result.reward().withheldReason())
				.isEqualTo(com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome.REWARD_SANCTIONED);
		assertThat(result.reward().tokensEarned()).isZero();
		assertThat(ledger.grants).isEmpty();
		assertThat(ledger.withheld).hasSize(1);
		assertThat(ledger.recorded()).isOne();
	}

	@Test
	void 한_문제도_못_맞히면_청구하지_않는다() {
		GameService service = ratingService(List.of(rated(1, 1, 1000), rated(2, 1, 1700)));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		GameAnswerResult result = service.answer(GameKind.RATING, gameId, ME, 1L);

		assertThat(result.done()).isTrue();
		assertThat(result.totalEarned()).isZero();
		assertThat(ledger.grants).isEmpty();
		assertThat(ledger.recorded()).isZero();
	}

	@Test
	void 보상이_터져도_채점은_그대로다() {
		// 체인이 안 받아도 맞힌 것은 맞힌 것이다. 「틀렸습니다」로 뒤집으면 안 된다
		ledger.grantThrows = true;
		GameService service = ratingService(List.of(rated(1, 1, 1000), rated(2, 1, 1700)));
		String gameId = service.start(GameKind.RATING, ME).gameId();

		GameAnswerResult result = service.answer(GameKind.RATING, gameId, ME, 2L);

		assertThat(result.correct()).isTrue();
		assertThat(result.totalEarned()).isEqualTo(2);
		assertThat(result.done()).isTrue();
	}

	/* ── 전체 정답률 ──────────────────────────────────────── */

	@Test
	void 전체_정답률은_내_성적이_아니라_모두의_성적이다() {
		// 같은 저장소를 쓰는 두 판. 한 사람은 맞히고 한 사람은 틀린다
		GameService first = ratingService(List.of(rated(1, 1, 1000), rated(2, 1, 1700)));
		first.answer(GameKind.RATING, first.start(GameKind.RATING, ME).gameId(), ME, 2L);

		GameService second = ratingService(List.of(rated(1, 1, 1000), rated(2, 1, 1700)));
		GameAnswerResult wrong =
				second.answer(GameKind.RATING, second.start(GameKind.RATING, OTHER).gameId(), OTHER, 1L);

		assertThat(wrong.accuracy()).isEqualTo(0.5);
	}
	/** 지금 문제의 정답. 세션을 들여다봐야 알 수 있다 — 응답에는 안 나온다. */
	private long pickAnswer(String gameId) {
		return store.find(gameId).orElseThrow().current().answerArtworkId();
	}
}
