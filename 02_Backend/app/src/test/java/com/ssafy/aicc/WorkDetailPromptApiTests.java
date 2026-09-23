package com.ssafy.aicc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

/**
 * `GET /api/works/{workId}` 의 <b>프롬프트 공개 규칙</b>.
 *
 * <p><b>공개 범위는 남에게 감추는 규칙이지 주인에게 감추는 규칙이 아니다.</b>
 *
 * <p>전에는 그렇지 않았다. 스튜디오 생성물은 {@code PRIVATE} 로 만들어지는데 그 분기가
 * {@code isMine} 을 안 봐서 <b>자기가 쓴 프롬프트를 자기가 못 봤다.</b> 그래서 등록
 * 확인 화면의 모델·프롬프트 칸이 비어 있었고, 그대로 등록하면 「반영이 안 된다」로 보였다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class WorkDetailPromptApiTests {

	private static final String PATH = "/api/works/{workId}";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	/** 주인은 {@code private} 인 자기 프롬프트를 본다. <b>이 시험이 이 변경의 핵심이다.</b> */
	@Test
	void showsThePrivatePromptToItsOwner() throws Exception {
		long userId = user();
		long workId = artwork(userId, "PRIVATE", null);

		mockMvc.perform(get(PATH, workId).with(authentication(actor(userId))))
				.andExpect(status().isOk())
				// **공개 범위는 진짜 값을 보낸다.** public 으로 바꿔 보내면 화면이
				// 「이미 공개했다」로 읽어 공개 범위 선택이 어긋난다.
				.andExpect(jsonPath("$.data.prompt.visibility").value("private"))
				.andExpect(jsonPath("$.data.prompt.text").value("a sleeping cat"))
				.andExpect(jsonPath("$.data.prompt.model").value("sdxl-base"));
	}

	/** 남에게는 여전히 감춘다. 이게 무너지면 공개 범위가 의미를 잃는다. */
	@Test
	void hidesThePrivatePromptFromEveryoneElse() throws Exception {
		long workId = artwork(user(), "PRIVATE", null);

		mockMvc.perform(get(PATH, workId).with(authentication(actor(user()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.prompt.visibility").value("private"))
				.andExpect(jsonPath("$.data.prompt.text").doesNotExist())
				.andExpect(jsonPath("$.data.prompt.model").doesNotExist());
	}

	/** 로그인하지 않은 사람에게도 감춘다. */
	@Test
	void hidesThePrivatePromptFromAnonymousViewers() throws Exception {
		long workId = artwork(user(), "PRIVATE", null);

		mockMvc.perform(get(PATH, workId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.prompt.text").doesNotExist());
	}

	/**
	 * 판매 중이어도 주인은 본문과 <b>가격을 함께</b> 본다.
	 *
	 * <p>자기가 얼마에 걸어 뒀는지 알아야 한다.
	 */
	@Test
	void showsBothTheTextAndThePriceToTheOwnerOfAPaidPrompt() throws Exception {
		long userId = user();
		long workId = artwork(userId, "FOR_SALE", java.math.BigInteger.valueOf(5));

		mockMvc.perform(get(PATH, workId).with(authentication(actor(userId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.prompt.visibility").value("for_sale"))
				.andExpect(jsonPath("$.data.prompt.text").value("a sleeping cat"))
				.andExpect(jsonPath("$.data.prompt.price").value("5"));
	}

	/** 남에게는 가격만 간다. 본문은 산 사람에게만 열려야 한다. */
	@Test
	void showsOnlyThePriceToOthers() throws Exception {
		long workId = artwork(user(), "FOR_SALE", java.math.BigInteger.valueOf(5));

		mockMvc.perform(get(PATH, workId).with(authentication(actor(user()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.prompt.price").value("5"))
				.andExpect(jsonPath("$.data.prompt.text").doesNotExist());
	}

	/** 공개면 누구나 본다. 기존 동작이 그대로여야 한다. */
	@Test
	void keepsThePublicPromptVisibleToEveryone() throws Exception {
		long workId = artwork(user(), "PUBLIC", null);

		mockMvc.perform(get(PATH, workId).with(authentication(actor(user()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.prompt.visibility").value("public"))
				.andExpect(jsonPath("$.data.prompt.text").value("a sleeping cat"));
	}

	// ── 거들기 ────────────────────────────────────────────────

	/** ck_users_nickname_length 가 <b>2~12자</b>를 요구한다. 넘으면 INSERT 가 거절된다. */
	private long user() {
		return jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "p" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
	}

	/**
	 * 공개된 생성 작품 하나.
	 *
	 * <p>{@code ck_artworks_upload_state} 가 업로드가 끝난 상태에 치수·해시까지 요구한다.
	 *
	 * <p><b>대표 화풍 태그가 있어야 조회된다.</b> {@code findViewableById} 가
	 * {@code artwork_tags(primary_style = true)} 를 INNER JOIN 하므로, 없으면 작품이
	 * 존재해도 404 다.
	 */
	private long artwork(long userId, String visibility, java.math.BigInteger price) {
		long workId = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, origin, status, image_object_key, image_original_filename,
				    image_content_type, image_size_bytes, image_width, image_height,
				    image_sha256_hash, upload_expires_at, upload_completed_at
				)
				VALUES (:u, '프롬프트 시험', 'GENERATED', 'ACTIVE', :k, 'x.png', 'image/png',
				        1024, 1024, 1024, :s,
				        CURRENT_TIMESTAMP + INTERVAL '15 minutes', CURRENT_TIMESTAMP)
				RETURNING id""")
				.param("u", userId)
				.param("k", "works/" + userId + "/" + UUID.randomUUID() + ".png")
				.param("s", UUID.randomUUID().toString().replace("-", "")
						+ UUID.randomUUID().toString().replace("-", ""))
				.query(Long.class).single();
		jdbc.sql("""
				INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)
				VALUES (:a, (SELECT id FROM tags WHERE category = 'STYLE' AND active ORDER BY id LIMIT 1),
				        true, 'AI')""")
				.param("a", workId).update();
		jdbc.sql("""
				INSERT INTO artwork_generation_metadata
				    (artwork_id, prompt, model_name, seed, prompt_visibility, prompt_price_raw)
				VALUES (:a, 'a sleeping cat', 'sdxl-base', '42', :v, :p)""")
				.param("a", workId).param("v", visibility).param("p", price)
				.update();
		return workId;
	}

	private static UsernamePasswordAuthenticationToken actor(long userId) {
		AuthenticatedPrincipal principal = () -> userId;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
