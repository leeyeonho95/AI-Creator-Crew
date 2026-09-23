package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * 멘토 자격(SC-18).
 *
 * <p><b>멘토는 신청하는 것이 아니라 조건을 채우면 열린다.</b> 그런데 그 조건을 판정해
 * {@code is_mentor} 를 켜주는 코드가 어디에도 없어서, 그 칸을 조건으로 쓰는 동안 멘토 찾기가
 * 늘 비어 있었다. 자격으로 뽑고, 사람이 정하는 것은 「그래도 안 하겠다」뿐이다.
 *
 * <p>⚠ 기준은 명세보다 느슨하다. 명세는 「최근 12시즌 중 배지 3개」인데 배지는 시즌이
 * 봉인돼야 생긴다 — 봉인된 시즌이 없으면 그 규칙으로는 아무도 멘토가 못 된다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class MentorEligibilityApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private ArtworkImageUrlResolver imageUrlResolver;

	private long viewerId;
	private long qualifiedId;
	private long thinId;
	private long styleTagId;

	@BeforeEach
	void seed() {
		viewerId = insertUser("vw");
		qualifiedId = insertUser("qa");
		thinId = insertUser("th");
		styleTagId = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1")
				.query(Long.class).single();
		when(imageUrlResolver.resolve(anyString())).thenReturn("https://signed.example/x");
	}

	@AfterEach
	void cleanUp() {
		for (long id : List.of(viewerId, qualifiedId, thinId)) {
			jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id IN"
					+ " (SELECT id FROM artworks WHERE creator_id = :id)").param("id", id).update();
			jdbc.sql("DELETE FROM artwork_tags WHERE artwork_id IN"
					+ " (SELECT id FROM artworks WHERE creator_id = :id)").param("id", id).update();
			jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", id).update();
		}
	}

	/** <b>is_mentor 를 켜지 않아도 자격만으로 목록에 뜬다.</b> 이게 이 변경의 전부다. */
	@Test
	void listsAQualifiedCreatorWithoutAnyOptIn() throws Exception {
		rated(qualifiedId, 1500);
		rated(qualifiedId, 1400);
		rated(qualifiedId, 1300);

		mockMvc.perform(get("/api/mentors").with(authentication(actor(viewerId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath(itemById(qualifiedId)).exists());

		// 켜준 적이 없다는 것을 못박는다
		org.assertj.core.api.Assertions.assertThat(
						jdbc.sql("SELECT is_mentor FROM users WHERE id = :id")
								.param("id", qualifiedId).query(Boolean.class).single())
				.isFalse();
	}

	/** 두 장뿐이면 자격이 없다. 창작자 랭킹과 같은 규칙이다(RTG-05). */
	@Test
	void leavesOutSomeoneWithOnlyTwoEligibleWorks() throws Exception {
		rated(thinId, 1500);
		rated(thinId, 1400);

		mockMvc.perform(get("/api/mentors").with(authentication(actor(viewerId))))
				.andExpect(jsonPath(itemById(thinId)).doesNotExist());
	}

	/** 20경기를 못 채운 작품은 안 센다. */
	@Test
	void ignoresWorksBelowTwentyMatches() throws Exception {
		rated(thinId, 1500, RatingDisclosure.RANK_ELIGIBLE_FROM - 1);
		rated(thinId, 1400, RatingDisclosure.RANK_ELIGIBLE_FROM - 1);
		rated(thinId, 1300, RatingDisclosure.RANK_ELIGIBLE_FROM - 1);

		mockMvc.perform(get("/api/mentors").with(authentication(actor(viewerId))))
				.andExpect(jsonPath(itemById(thinId)).doesNotExist());
	}

	/** <b>자격이 있어도 안 할 수 있다.</b> 끄면 목록에서 빠지고, 다시 켜면 돌아온다. */
	@Test
	void honoursOptingOut() throws Exception {
		rated(qualifiedId, 1500);
		rated(qualifiedId, 1400);
		rated(qualifiedId, 1300);

		setMentorActive(qualifiedId, false);
		mockMvc.perform(get("/api/mentors").with(authentication(actor(viewerId))))
				.andExpect(jsonPath(itemById(qualifiedId)).doesNotExist());

		setMentorActive(qualifiedId, true);
		mockMvc.perform(get("/api/mentors").with(authentication(actor(viewerId))))
				.andExpect(jsonPath(itemById(qualifiedId)).exists());
	}

	/**
	 * 설정 화면의 멘토 칸도 자격으로 열린다.
	 *
	 * <p>자격이 없으면 <b>객체째 null</b>이라 칸이 아예 안 나온다. 「단가 0원 멘토」를 그리면
	 * 안 된다.
	 */
	@Test
	void opensTheMentorBlockInSettingsByQualification() throws Exception {
		mockMvc.perform(get("/api/users/me/settings").with(authentication(actor(qualifiedId))))
				.andExpect(jsonPath("$.data.mentor").value(org.hamcrest.Matchers.nullValue()));

		rated(qualifiedId, 1500);
		rated(qualifiedId, 1400);
		rated(qualifiedId, 1300);

		mockMvc.perform(get("/api/users/me/settings").with(authentication(actor(qualifiedId))))
				.andExpect(jsonPath("$.data.mentor.active").value(true));
	}

	/** 자기 자신은 목록에 없다. 자기에게 물을 수 없다(컨트랙트도 SelfRequest 로 막는다). */
	@Test
	void hidesMyselfFromTheList() throws Exception {
		rated(viewerId, 1500);
		rated(viewerId, 1400);
		rated(viewerId, 1300);

		mockMvc.perform(get("/api/mentors").with(authentication(actor(viewerId))))
				.andExpect(jsonPath(itemById(viewerId)).doesNotExist());
	}

	// ── 거들기 ──────────────────────────────────────────────

	private static String itemById(long userId) {
		return "$.data.items[?(@.userId == '" + userId + "')]";
	}

	private void setMentorActive(long userId, boolean active) throws Exception {
		mockMvc.perform(patch("/api/users/me/settings")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"mentor\":{\"active\":" + active + "}}")
						.with(authentication(actor(userId))).with(csrf()))
				.andExpect(status().isOk());
	}

	private void rated(long creatorId, int points) {
		rated(creatorId, points, 20);
	}

	private void rated(long creatorId, int points, int matches) {
		String key = "works/mentor-eligibility/" + UUID.randomUUID() + ".png";
		long artworkId = jdbc.sql("INSERT INTO artworks (creator_id, title, status, origin, hidden,"
						+ " image_object_key, image_content_type, image_size_bytes, image_width,"
						+ " image_height, image_sha256_hash, upload_expires_at, upload_completed_at)"
						+ " VALUES (:c, '자격 점검', 'ACTIVE', 'UPLOADED', false, :k, 'image/png',"
						+ " 1000, 1024, 1024, :h, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id")
				.param("c", creatorId).param("k", key)
				.param("h", String.format("%064x", key.hashCode() & 0xffffffffL))
				.query(Long.class).single();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)"
						+ " VALUES (:a, :t, true, 'USER')")
				.param("a", artworkId).param("t", styleTagId).update();
		jdbc.sql("INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses,"
						+ " comparison_count, algorithm_version)"
						+ " VALUES (:a, :r, :w, 0, :c, 'elo-int-v1')")
				.param("a", artworkId).param("r", points * 1000L)
				.param("w", matches).param("c", matches).update();
	}

	private long insertUser(String prefix) {
		return jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", prefix + "-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
	}

	private UsernamePasswordAuthenticationToken actor(long id) {
		TokenSubject subject = new TokenSubject(id, UserRole.USER, UserStatus.ACTIVE);
		return new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
