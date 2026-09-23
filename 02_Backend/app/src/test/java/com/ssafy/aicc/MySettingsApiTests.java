package com.ssafy.aicc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.hamcrest.Matchers;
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
import com.ssafy.aicc.mentoring.service.MentoringPolicy;

/**
 * `GET·PATCH /api/users/me/settings` — 내 정보(SC-27).
 *
 * <p>화면은 <b>바뀐 칸만</b> 보낸다(`Partial<Settings>`). 전체를 덮어쓰면 두 탭에서 각각 다른
 * 항목을 바꿨을 때 나중 저장이 앞의 것을 되돌린다. 그래서 「보낸 것만 바뀌고 나머지는 그대로」가
 * 이 테스트의 핵심 단정이다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class MySettingsApiTests {

	private static final String CANONICAL = "/api/users/me/settings";
	private static final String ALIAS = "/api/me/settings";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long userId;

	@BeforeEach
	void seed() {
		userId = insertUser();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	/** V16 의 기본값이 그대로 나와야 한다. 가입 직후 화면이 자연스러운 값으로 골랐다. */
	@Test
	void servesTheDefaultsRightAfterSignup() throws Exception {
		mockMvc.perform(get(CANONICAL).with(authentication(actor(userId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.nickname").isString())
				.andExpect(jsonPath("$.data.handle").value("u" + userId))
				.andExpect(jsonPath("$.data").value(Matchers.hasKey("profileImage")))
				.andExpect(jsonPath("$.data.profileImage").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.data.publicProfile").value(true))
				.andExpect(jsonPath("$.data.rankVisible").value(true))
				// 화면 스키마는 소문자다. DB 는 다른 표와 같은 대문자를 쓴다.
				.andExpect(jsonPath("$.data.promptDefault").value("private"))
				// 멘토가 아니면 객체째 null 이다. 0 을 채우면 「단가 0원 멘토」가 뜬다.
				.andExpect(jsonPath("$.data").value(Matchers.hasKey("mentor")))
				.andExpect(jsonPath("$.data.mentor").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.data.notify.mentoringRequest").value(true))
				.andExpect(jsonPath("$.data.notify.mentoringAnswer").value(true))
				.andExpect(jsonPath("$.data.notify.tierChange").value(true))
				.andExpect(jsonPath("$.data.notify.weeklyDigest").value(true));
	}

	/** <b>보낸 칸만 바뀐다.</b> 하나를 껐다고 나머지가 기본값으로 돌아가면 안 된다. */
	@Test
	void changesOnlyWhatWasSent() throws Exception {
		mockMvc.perform(patchSettings("{\"rankVisible\":false}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.rankVisible").value(false))
				.andExpect(jsonPath("$.data.publicProfile").value(true))
				.andExpect(jsonPath("$.data.promptDefault").value("private"))
				.andExpect(jsonPath("$.data.notify.weeklyDigest").value(true));

		mockMvc.perform(patchSettings("{\"notify\":{\"weeklyDigest\":false}}"))
				.andExpect(jsonPath("$.data.notify.weeklyDigest").value(false))
				// 앞서 끈 것이 되살아나면 안 된다.
				.andExpect(jsonPath("$.data.rankVisible").value(false))
				// 같은 묶음의 나머지도 그대로다.
				.andExpect(jsonPath("$.data.notify.tierChange").value(true));
	}

	/** 화면은 소문자로 보내고 DB 는 대문자로 둔다. 되돌려 줄 때 다시 소문자다. */
	@Test
	void storesPromptDefaultInUpperCaseAndServesItLower() throws Exception {
		mockMvc.perform(patchSettings("{\"promptDefault\":\"for_sale\"}"))
				.andExpect(jsonPath("$.data.promptDefault").value("for_sale"));

		String stored = jdbc.sql("SELECT prompt_default FROM users WHERE id = :id")
				.param("id", userId).query(String.class).single();
		org.assertj.core.api.Assertions.assertThat(stored).isEqualTo("FOR_SALE");
	}

	/** 모르는 값은 거절한다. 제약(ck_users_prompt_default)에 닿기 전에 막는다. */
	@Test
	void rejectsAnUnknownPromptDefault() throws Exception {
		mockMvc.perform(patchSettings("{\"promptDefault\":\"everyone\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	/** 닉네임은 규칙이 있어 NicknameService 가 처리한다. 길이 제한이 그대로 걸려야 한다. */
	@Test
	void appliesTheNicknameRules() throws Exception {
		mockMvc.perform(patchSettings("{\"nickname\":\"바뀐이름\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.nickname").value("바뀐이름"));

		mockMvc.perform(patchSettings("{\"nickname\":\"가\"}"))
				.andExpect(status().isBadRequest());
	}

	/** 멘토가 되면 칸이 생긴다. 단가를 안 정했으면 0 이다 — 스키마가 null 을 못 받는다. */
	@Test
	void showsTheMentorBlockOnlyForMentors() throws Exception {
		jdbc.sql("UPDATE users SET is_mentor = true WHERE id = :id").param("id", userId).update();

		mockMvc.perform(get(CANONICAL).with(authentication(actor(userId))))
				.andExpect(jsonPath("$.data.mentor.active").value(true))
				/* 단가도 한도와 같이 **기본값**을 보여준다. 0 은 컨트랙트 범위(1~1000) 밖이라
				   「체인에 반영」이 영영 안 눌린다 — 자격이 계산으로 열리는 이상 출발값이 있어야
				   한다. 기존 멘토는 V24 가 같은 값으로 채웠다 */
				.andExpect(jsonPath("$.data.mentor.price").value(MentoringPolicy.DEFAULT_PRICE))
				/* 하루 한도는 다르다. **멘토 목록과 같은 기본값**이어야 한다 — 여기만 0 을 주던
				   탓에 같은 멘토가 목록에서는 「하루 3건」, 설정에서는 「하루 0건」이었고, 0 은
				   컨트랙트 범위(1~10) 밖이라 「체인에 반영」이 영영 안 눌렸다 */
				.andExpect(jsonPath("$.data.mentor.dailyLimit")
						.value(MentoringPolicy.DEFAULT_DAILY_LIMIT));

		mockMvc.perform(patchSettings("{\"mentor\":{\"price\":30,\"dailyLimit\":3}}"))
				.andExpect(jsonPath("$.data.mentor.price").value(30))
				.andExpect(jsonPath("$.data.mentor.dailyLimit").value(3));
	}

	/**
	 * 화면의 「사진 지우기」가 {@code {profileImage: null}} 만 보낸다.
	 * 업로드 경로가 없어 지울 것도 없지만, <b>400 이 되면 버튼이 깨진 것처럼 보인다.</b>
	 */
	@Test
	void acceptsTheProfileImageClearRequest() throws Exception {
		mockMvc.perform(patchSettings("{\"profileImage\":null}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.profileImage").value(Matchers.nullValue()));
	}

	/** 전환기 별칭도 같은 응답을 준다. */
	@Test
	void servesTheSameOnTheAlias() throws Exception {
		mockMvc.perform(get(ALIAS).with(authentication(actor(userId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.handle").value("u" + userId));
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(get(CANONICAL)).andExpect(status().isUnauthorized());
		mockMvc.perform(get(ALIAS)).andExpect(status().isUnauthorized());
	}

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder patchSettings(
			String body) {
		return patch(CANONICAL)
				.with(authentication(actor(userId))).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(body);
	}

	private long insertUser() {
		return jdbc.sql("INSERT INTO users (nickname) VALUES (:nickname) RETURNING id")
				.param("nickname", "설정-" + UUID.randomUUID().toString().substring(0, 6))
				.query(Long.class).single();
	}

	private UsernamePasswordAuthenticationToken actor(long id) {
		TokenSubject subject = new TokenSubject(id, UserRole.USER, UserStatus.ACTIVE);
		return new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
