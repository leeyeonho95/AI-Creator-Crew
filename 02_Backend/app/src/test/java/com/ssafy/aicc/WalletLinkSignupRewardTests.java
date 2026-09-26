package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * <b>기본 설정의 app 에서도 지갑 연결은 가입 보상 이벤트를 남긴다.</b>
 *
 * <p>예전에는 원격 모드·outbox 스위치 조합에 따라 원격 직접 호출(실패 시 로그만)이나 "보상 없음"으로
 * 갈라졌고, 어느 쪽이든 보상이 조용히 사라질 수 있었다. 이제 relay 가 꺼져 있어도 이벤트는 PENDING 으로
 * 남아 있다가 relay 를 켜면 나간다. 전달 자체는 {@code WalletLinkedOutboxIntegrationTests} 가 본다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class WalletLinkSignupRewardTests {

	private static final String WALLET = "0x7777777777777777777777777777777777770001";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long userId;

	@BeforeEach
	void seed() {
		userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "wl-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM identity_outbox WHERE aggregate_id = :id").param("id", Long.toString(userId)).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	@Test
	void recordsTheSignupRewardEventEvenWithoutARelay() throws Exception {
		mockMvc.perform(patch("/api/users/me/wallet")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"walletAddress\":\"" + WALLET + "\"}")
						.with(authentication(actor())).with(csrf()))
				.andExpect(status().isNoContent());

		List<String> statuses = jdbc.sql("SELECT status FROM identity_outbox"
						+ " WHERE aggregate_id = :id AND event_type = 'identity.wallet-linked.v1'")
				.param("id", Long.toString(userId))
				.query(String.class).list();
		assertThat(statuses).containsExactly("PENDING");
	}

	private UsernamePasswordAuthenticationToken actor() {
		TokenSubject subject = new TokenSubject(userId, UserRole.USER, UserStatus.ACTIVE);
		return new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
