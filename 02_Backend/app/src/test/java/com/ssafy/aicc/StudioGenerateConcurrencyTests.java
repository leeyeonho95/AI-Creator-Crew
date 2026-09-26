package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.studio.application.GpuJobPublisher;
import com.ssafy.aicc.studio.application.StudioGenerateCommand;
import com.ssafy.aicc.studio.application.StudioGenerateService;
import com.ssafy.aicc.studio.application.TokenBalancePort;

/**
 * 같은 사용자가 동시에 생성을 눌렀을 때 잔액보다 많이 사지 못하는지.
 *
 * <p>순차 요청만 보는 테스트로는 이 경로가 잡히지 않는다. Postgres 기본 READ COMMITTED 에서는
 * 두 트랜잭션이 서로의 미커밋 홀드를 못 보므로, 잠금이 없으면 <b>둘 다 같은 잔액을 보고 통과한다.</b>
 * 환불 경로가 없어서 한 장은 영원히 정산되지 않는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class StudioGenerateConcurrencyTests {

	/**
	 * `sdxl-base` 단가. <b>DB 에서 읽는다.</b>
	 *
	 * <p>3 을 박아 두었다가 2026-09-23 에 단가를 30 으로 올리면서 깨졌다. 이 시험이
	 * 확인하려는 것은 「같은 잔액으로 두 번 못 쓴다」이지 단가가 아니다.
	 */
	private int price;

	@Autowired
	private StudioGenerateService generateService;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private GpuJobPublisher publisher;

	@MockitoBean
	private TokenBalancePort tokenBalancePort;

	private long userId;

	@BeforeEach
	void seed() {
		price = jdbc.sql("SELECT price_token FROM studio_models WHERE id = 'sdxl-base'")
				.query(Integer.class).single();
		userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:nickname) RETURNING id")
				.param("nickname", "cc-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	/** 잔액 3 T, 단가 3 T. 두 탭에서 동시에 눌러도 한 건만 통과해야 한다. */
	@Test
	void doesNotLetTwoConcurrentRequestsSpendTheSameBalance() throws Exception {
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.of(price));

		int attempts = 4;
		CountDownLatch ready = new CountDownLatch(attempts);
		CountDownLatch go = new CountDownLatch(1);
		AtomicInteger accepted = new AtomicInteger();
		AtomicInteger refused = new AtomicInteger();
		ExecutorService pool = Executors.newFixedThreadPool(attempts);

		try {
			List<CompletableFuture<Void>> futures = java.util.stream.IntStream.range(0, attempts)
					.mapToObj(index -> CompletableFuture.runAsync(() -> {
						ready.countDown();
						try {
							go.await();
						} catch (InterruptedException interrupted) {
							Thread.currentThread().interrupt();
							throw new IllegalStateException(interrupted);
						}
						try {
							generateService.generate(new StudioGenerateCommand(
									// 시드는 안 준다. 워커가 무작위로 고른다 — 동시성만 보는 시험이다.
									userId, "sdxl-base", "a cat", "", "1:1", 1024, null, null));
							accepted.incrementAndGet();
						} catch (BusinessException expected) {
							refused.incrementAndGet();
						}
					}, pool))
					.toList();

			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			go.countDown();
			CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);
		} finally {
			pool.shutdownNow();
		}

		assertThat(accepted.get()).isEqualTo(1);
		assertThat(refused.get()).isEqualTo(attempts - 1);
		assertThat(heldAmount()).isEqualTo(price);
	}

	private long heldAmount() {
		return jdbc.sql("SELECT coalesce(sum(hold_amount), 0) FROM studio_generate_jobs"
						+ " WHERE user_id = :id AND status IN ('QUEUED', 'RUNNING', 'SUCCEEDED')")
				.param("id", userId)
				.query(Long.class).single();
	}
}
