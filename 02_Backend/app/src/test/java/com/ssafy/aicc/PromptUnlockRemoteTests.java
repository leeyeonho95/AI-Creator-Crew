package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.ssafy.aicc.artwork.service.PromptUnlockService;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.common.error.BusinessException;

/**
 * 프롬프트 열람권 확인은 Blockchain Service 원격 호출이다.
 *
 * <p><b>그 호출을 기다리는 동안 DB 트랜잭션이 열려 있으면 안 된다.</b> 연결·응답 대기가 수 초
 * 걸릴 수 있어서, 트랜잭션 안에서 부르면 느린 체인 하나가 app 커넥션 풀을 말린다.
 *
 * <p>설정은 {@code StudioSettleApiTests} 와 같게 둬서 Spring 컨텍스트를 함께 쓴다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.blockchain.remote.enabled=true",
		"aicc.blockchain.remote.base-url=http://localhost:1",
		"aicc.blockchain.remote.internal-key=test",
		"aicc.blockchain.work-registration.enabled=false",
		"aicc.blockchain.mentoring-release.enabled=false",
		"aicc.blockchain.mentoring-refund.enabled=false"
})
@AutoConfigureMockMvc
class PromptUnlockRemoteTests {

	private static final String WALLET = "0xabc0000000000000000000000000000000000077";

	@Autowired
	private PromptUnlockService service;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private BlockchainRemoteClient blockchain;

	private long buyerId;

	@BeforeEach
	void seed() {
		buyerId = jdbc.sql("INSERT INTO users (nickname, wallet_address) VALUES (:n, :w) RETURNING id")
				.param("n", "pu-" + UUID.randomUUID().toString().substring(0, 8))
				.param("w", WALLET)
				.query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", buyerId).update();
	}

	@Test
	void doesNotHoldATransactionWhileAskingTheBlockchainService() {
		AtomicBoolean inTransaction = new AtomicBoolean(true);
		when(blockchain.promptHasAccess(anyLong(), anyString())).thenAnswer(invocation -> {
			inTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
			return false;
		});

		// 아직 안 샀으면 409 다. 여기서 보려는 것은 그 전에 부른 원격 호출의 상태다
		assertThatThrownBy(() -> service.record(buyerId, 1L, null)).isInstanceOf(BusinessException.class);

		assertThat(inTransaction).isFalse();
	}
}
