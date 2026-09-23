package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.OptionalLong;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.studio.application.GpuJobPublisher;
import com.ssafy.aicc.studio.application.TokenBalancePort;

/**
 * `GET /api/tokens/balance`(`api-specification.md` §4.7).
 *
 * <p>스튜디오의 문·비용 패널·생성 게이트가 이 값 하나를 본다. <b>0과 「모른다」를 가르는
 * 것이 이 API 의 전부</b>라 그 둘을 먼저 본다 — 지갑을 연결하지 않은 사람에게
 * 「0 T · 토큰 부족」이라고 하면 투표하러 보내게 되는데, 정작 할 일은 지갑 연결이다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class TokenBalanceApiTests {

	/** V11 시드의 단가 3짜리 모델. 홀드를 만들 때 쓴다. */
	private static final String MODEL = "sdxl-base";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	/** 생성 한 장 값. 홀드가 이만큼 잡힌다. **숫자를 박지 않는다** — 단가는 바뀐다 */
	private int basePrice;

	@MockitoBean
	private TokenBalancePort tokenBalancePort;

	/** 홀드를 만들려면 생성 API 를 타야 한다. 브로커는 띄우지 않는다. */
	@MockitoBean
	private GpuJobPublisher publisher;

	private long userId;

	@BeforeEach
	void seed() {
		basePrice = jdbc.sql("SELECT price_token FROM studio_models WHERE id = 'sdxl-base'")
				.query(Integer.class).single();
		userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:nickname) RETURNING id")
				.param("nickname", "tb-" + java.util.UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.empty());
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	/**
	 * 지갑 미연결·체인 미연동은 <b>0이 아니라 null</b> 이다.
	 *
	 * <p>여기서 0을 주면 화면이 「토큰이 없다」로 읽고 투표하러 보낸다. 실제로 필요한 것은
	 * 지갑 연결이라 안내가 통째로 틀린다.
	 */
	@Test
	void saysItDoesNotKnowRatherThanZero() throws Exception {
		mockMvc.perform(get("/api/tokens/balance").with(authentication(actor())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.balance").doesNotExist())
				.andExpect(jsonPath("$.data.available").doesNotExist())
				.andExpect(jsonPath("$.data.held").value(0))
				.andExpect(jsonPath("$.data.provider").value("none"))
				.andExpect(jsonPath("$.data.asOf").isString());
	}

	@Test
	void answersTheChainBalanceWhenTheWalletIsLinked() throws Exception {
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.of(12));

		mockMvc.perform(get("/api/tokens/balance").with(authentication(actor())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.balance").value(12))
				.andExpect(jsonPath("$.data.held").value(0))
				.andExpect(jsonPath("$.data.available").value(12))
				.andExpect(jsonPath("$.data.provider").value("chain"));
	}

	/**
	 * 잡아둔 토큰은 이미 쓴 것으로 본다.
	 *
	 * <p>화면이 빼지 않는다 — 다른 탭에서 동시에 만들면 프론트 계산이 어긋난다.
	 * {@code StudioGenerateService} 의 가용 잔액과 같은 값이어야 한다.
	 */
	@Test
	void subtractsWhatGenerationIsHolding() throws Exception {
		// 한 장은 만들 수 있어야 홀드가 생긴다. 단가가 바뀌어도 따라가게 기준을 단가로 둔다
		long funded = basePrice + 9L;
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.of(funded));
		generateOnce();

		mockMvc.perform(get("/api/tokens/balance").with(authentication(actor())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.balance").value(funded))
				// 한 장 값이 곧 홀드다. 숫자를 박으면 단가를 올릴 때마다 깨진다
				.andExpect(jsonPath("$.data.held").value(basePrice))
				.andExpect(jsonPath("$.data.available").value(funded - basePrice));
	}

	/** 잔액을 몰라도 홀드는 센다. 「모른다 + 3 T 잡혀 있다」가 「모른다」보다 낫다. */
	@Test
	void countsHoldsEvenWhenTheBalanceIsUnknown() throws Exception {
		// 홀드를 만들 때만 잔액을 알려주고, 조회 시점에는 다시 모르는 상태로 돌린다.
		// 한 장은 만들 수 있어야 홀드가 생긴다. 단가가 바뀌어도 따라가게 기준을 단가로 둔다
		long funded = basePrice + 9L;
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.of(funded));
		generateOnce();
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.empty());

		mockMvc.perform(get("/api/tokens/balance").with(authentication(actor())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.balance").doesNotExist())
				.andExpect(jsonPath("$.data.held").value(basePrice))
				.andExpect(jsonPath("$.data.available").doesNotExist());
	}

	/**
	 * RPC 장애를 「모른다」로 뭉개지 않는다.
	 *
	 * <p>뭉개면 장애 동안 유료 게이트가 사라진다. 화면도 이 값으로 만들기 버튼을 잠그므로,
	 * 표시와 게이트의 판정이 갈리면 「0 T 부족」이라 해놓고 눌러도 503 이 되는 상태가 된다.
	 */
	@Test
	void failsLoudlyWhenTheChainIsUnreachable() throws Exception {
		when(tokenBalancePort.balanceOf(userId)).thenThrow(new BusinessException(
				CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "토큰 잔액을 확인할 수 없습니다."));

		mockMvc.perform(get("/api/tokens/balance").with(authentication(actor())))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("EXTERNAL_SERVICE_UNAVAILABLE"));
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(get("/api/tokens/balance"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	private void generateOnce() throws Exception {
		mockMvc.perform(post("/api/studio/generate").with(authentication(actor())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"modelId\":\"" + MODEL + "\",\"prompt\":\"a watercolor cat\","
								+ "\"negative\":\"\",\"aspect\":\"1:1\",\"resolution\":1024}"))
				.andExpect(status().isAccepted());
		assertThat(jdbc.sql("SELECT CAST(COUNT(*) AS integer) FROM studio_generate_jobs WHERE user_id = :id")
				.param("id", userId).query(Integer.class).single()).isEqualTo(1);
	}

	private UsernamePasswordAuthenticationToken actor() {
		long id = userId;
		AuthenticatedPrincipal principal = () -> id;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
