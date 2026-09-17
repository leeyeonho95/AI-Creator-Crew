package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.ssafy.aicc.evaluation.pairing.DrawnPair;
import com.ssafy.aicc.evaluation.pairing.GapBand;
import com.ssafy.aicc.evaluation.pairing.PlayMode;
import com.ssafy.aicc.evaluation.session.IssuedPair;
import com.ssafy.aicc.evaluation.session.PlaySessionProperties;
import com.ssafy.aicc.evaluation.session.PlaySessionState;
import com.ssafy.aicc.evaluation.session.PlaySessionStatus;
import com.ssafy.aicc.evaluation.session.PlaySessionStore;
import com.ssafy.aicc.evaluation.session.PlaySessionStore.CompleteResult;
import com.ssafy.aicc.evaluation.session.PlaySessionStore.ConsumeResult;
import com.ssafy.aicc.evaluation.session.PlaySessionStore.IssueResult;
import com.ssafy.aicc.evaluation.session.PlaySessionStore.IssueStatus;

/**
 * Redis 세션 저장소의 원자 연산을 Testcontainers Redis로 확인한다. 로컬 Docker Redis는 건드리지 않는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RedisPlaySessionStoreIntegrationTests {

	private static final Instant NOW = Instant.parse("2026-09-15T02:00:00Z");

	@Autowired
	private PlaySessionStore store;

	@Autowired
	private PlaySessionProperties properties;

	@Autowired
	private StringRedisTemplate redis;

	@Test
	void createsSessionAndReadsItBackWithTtl() {
		PlaySessionState state = PlaySessionState.start(7L, 3L, PlayMode.RECOMMENDED, 10, NOW);

		store.create(state);

		assertThat(store.find(state.sessionId())).contains(state);
		Long ttl = redis.getExpire("aicc:play:session:" + state.sessionId(), TimeUnit.SECONDS);
		assertThat(ttl).isBetween(properties.sessionTtl().toSeconds() - 60, properties.sessionTtl().toSeconds());
		assertThat(store.find("missing")).isEmpty();
	}

	@Test
	void issueThenPeekReturnsTheSamePairsInOrder() {
		PlaySessionState state = start(10);

		IssueResult result = store.issue(state.sessionId(), pairs(0, 3));

		assertThat(result.status()).isEqualTo(IssueStatus.ISSUED);
		assertThat(result.issued()).hasSize(3);
		List<IssuedPair> first = store.peek(state.sessionId(), 3);
		List<IssuedPair> again = store.peek(state.sessionId(), 3);
		assertThat(first).isEqualTo(result.issued());
		assertThat(again).isEqualTo(first);
		assertThat(store.find(state.sessionId()).orElseThrow().issuedPairs()).isEqualTo(3);
		assertThat(redis.opsForSet().size("aicc:play:session:" + state.sessionId() + ":shown")).isEqualTo(6);
		assertThat(store.peek(state.sessionId(), 1)).containsExactly(first.get(0));
	}

	@Test
	void consumesEachPairExactlyOnceAndReportsWhy() {
		PlaySessionState state = start(10);
		PlaySessionState other = start(10);
		String pairId = store.issue(state.sessionId(), pairs(0, 1)).issued().get(0).pairId();

		assertThat(store.consume(state.sessionId(), pairId)).isEqualTo(ConsumeResult.CONSUMED);
		assertThat(store.consume(state.sessionId(), pairId)).isEqualTo(ConsumeResult.PAIR_NOT_FOUND);
		assertThat(store.find(state.sessionId()).orElseThrow().donePairs()).isEqualTo(1);
		assertThat(store.peek(state.sessionId(), 3)).isEmpty();

		String otherPair = store.issue(other.sessionId(), pairs(0, 1)).issued().get(0).pairId();
		assertThat(store.consume(state.sessionId(), otherPair)).isEqualTo(ConsumeResult.SESSION_MISMATCH);
		assertThat(store.consume("no-such-session", otherPair)).isEqualTo(ConsumeResult.SESSION_NOT_FOUND);
		assertThat(store.consume(other.sessionId(), otherPair)).isEqualTo(ConsumeResult.CONSUMED);
	}

	@Test
	void completeDiscardsQueueAndBlocksFurtherActivity() {
		PlaySessionState state = start(10);
		List<IssuedPair> issued = store.issue(state.sessionId(), pairs(0, 3)).issued();

		assertThat(store.complete(state.sessionId())).isEqualTo(CompleteResult.COMPLETED);
		assertThat(store.complete(state.sessionId())).isEqualTo(CompleteResult.ALREADY_COMPLETED);
		assertThat(store.complete("no-such-session")).isEqualTo(CompleteResult.SESSION_NOT_FOUND);

		PlaySessionState completed = store.find(state.sessionId()).orElseThrow();
		assertThat(completed.status()).isEqualTo(PlaySessionStatus.COMPLETED);
		assertThat(store.peek(state.sessionId(), 3)).isEmpty();
		for (IssuedPair pair : issued) {
			assertThat(redis.hasKey("aicc:play:pair:" + pair.pairId())).isFalse();
		}
		assertThat(store.issue(state.sessionId(), pairs(3, 1)).status()).isEqualTo(IssueStatus.SESSION_COMPLETED);
		assertThat(store.consume(state.sessionId(), issued.get(0).pairId())).isEqualTo(ConsumeResult.SESSION_COMPLETED);
		Long ttl = redis.getExpire("aicc:play:session:" + state.sessionId(), TimeUnit.SECONDS);
		assertThat(ttl).isBetween(1L, properties.completedTtl().toSeconds());
	}

	@Test
	void respectsTargetAndQueueLimits() {
		PlaySessionState targeted = start(2);
		IssueResult first = store.issue(targeted.sessionId(), pairs(0, 3));
		assertThat(first.status()).isEqualTo(IssueStatus.ISSUED);
		assertThat(first.issued()).hasSize(2);
		assertThat(store.issue(targeted.sessionId(), pairs(2, 1)).status()).isEqualTo(IssueStatus.TARGET_REACHED);

		PlaySessionState endless = start(null);
		assertThat(store.issue(endless.sessionId(), pairs(0, 3)).issued()).hasSize(properties.maxPrefetch());
		assertThat(store.issue(endless.sessionId(), pairs(3, 3)).status()).isEqualTo(IssueStatus.QUEUE_FULL);
		String consumed = store.peek(endless.sessionId(), 1).get(0).pairId();
		assertThat(store.consume(endless.sessionId(), consumed)).isEqualTo(ConsumeResult.CONSUMED);
		assertThat(store.issue(endless.sessionId(), pairs(3, 3)).issued()).hasSize(1);
		assertThat(store.find(endless.sessionId()).orElseThrow().issuedPairs()).isEqualTo(4);
	}

	/**
	 * 보여 줄 수 없어 버린 Pair는 목표 몫을 돌려줘야 한다. 목표 제한이 `issuedPairs` 기준이면 버린 만큼
	 * 목표가 깎여 10쌍 세션이 9쌍에서 끝난다. `donePairs + 큐 길이` 기준이어야 한다(api.md 2.4 처리 3).
	 */
	@Test
	void refundsTheTargetBudgetWhenAPairIsDiscarded() {
		PlaySessionState targeted = start(2);
		assertThat(store.issue(targeted.sessionId(), pairs(0, 2)).issued()).hasSize(2);
		assertThat(store.issue(targeted.sessionId(), pairs(2, 1)).status()).isEqualTo(IssueStatus.TARGET_REACHED);

		String discarded = store.peek(targeted.sessionId(), 1).get(0).pairId();
		store.discard(targeted.sessionId(), discarded);

		// 버린 자리만큼 다시 발급할 수 있다.
		assertThat(store.issue(targeted.sessionId(), pairs(2, 1)).issued()).hasSize(1);
		// 그 뒤에는 다시 목표에 도달한다.
		assertThat(store.issue(targeted.sessionId(), pairs(3, 1)).status())
				.isEqualTo(IssueStatus.TARGET_REACHED);
		// 버린 Pair는 큐에서 사라졌고 다시 나오지도 않는다.
		assertThat(store.peek(targeted.sessionId(), 3))
				.extracting(IssuedPair::pairId)
				.doesNotContain(discarded);
	}

	/** 투표로 소비한 Pair는 목표 몫을 돌려주지 않는다. donePairs가 늘어 합이 유지된다. */
	@Test
	void doesNotRefundTheTargetBudgetForAConsumedPair() {
		PlaySessionState targeted = start(2);
		assertThat(store.issue(targeted.sessionId(), pairs(0, 2)).issued()).hasSize(2);

		String consumed = store.peek(targeted.sessionId(), 1).get(0).pairId();
		assertThat(store.consume(targeted.sessionId(), consumed)).isEqualTo(ConsumeResult.CONSUMED);

		assertThat(store.issue(targeted.sessionId(), pairs(2, 1)).status())
				.isEqualTo(IssueStatus.TARGET_REACHED);
	}

	@Test
	void concurrentConsumeOfTheSamePairSucceedsExactlyOnce() throws Exception {
		PlaySessionState state = start(null);
		String pairId = store.issue(state.sessionId(), pairs(0, 1)).issued().get(0).pairId();
		CountDownLatch startGate = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			CompletableFuture<ConsumeResult> one = consumeAsync(state.sessionId(), pairId, startGate, executor);
			CompletableFuture<ConsumeResult> two = consumeAsync(state.sessionId(), pairId, startGate, executor);
			startGate.countDown();

			assertThat(List.of(one.join(), two.join()))
					.containsExactlyInAnyOrder(ConsumeResult.CONSUMED, ConsumeResult.PAIR_NOT_FOUND);
			assertThat(store.find(state.sessionId()).orElseThrow().donePairs()).isEqualTo(1);
		} finally {
			executor.shutdown();
			assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
		}
	}

	@Test
	void issuingIntoUnknownSessionFails() {
		assertThat(store.issue("ghost", pairs(0, 1)).status()).isEqualTo(IssueStatus.SESSION_NOT_FOUND);
		assertThat(store.peek("ghost", 3)).isEmpty();
	}

	private PlaySessionState start(Integer targetPairs) {
		PlaySessionState state = PlaySessionState.start(7L, 3L, PlayMode.RECOMMENDED, targetPairs, NOW);
		store.create(state);
		return state;
	}

	/** 작품 ID가 겹치지 않는 가짜 추첨 결과. position은 startPosition부터 순서대로. */
	private static List<DrawnPair> pairs(int startPosition, int count) {
		List<DrawnPair> drawn = new java.util.ArrayList<>(count);
		for (int index = 0; index < count; index++) {
			int position = startPosition + index;
			long left = 1_000L + position * 2L;
			drawn.add(new DrawnPair(left, left + 1, position % 10 == 5, GapBand.NEAR, position));
		}
		return drawn;
	}

	private CompletableFuture<ConsumeResult> consumeAsync(
			String sessionId, String pairId, CountDownLatch startGate, ExecutorService executor) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				startGate.await();
				return store.consume(sessionId, pairId);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(exception);
			}
		}, executor);
	}
}
