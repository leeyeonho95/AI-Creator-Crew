package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * 멘토 프로필과 화풍 거르기(SC-18 · SC-19).
 *
 * <p>배포 뒤 <b>목록에 뜬 사람을 눌러도 전부 「멘토가 아닙니다」</b>였다. 원인은 데이터가 아니라
 * {@code MentorBadgeCounter} 가 랭킹에 {@code limit=100} 을 물은 것이었다 — 랭킹의 최대치는
 * 50 이라 첫 화풍 첫 달에서 바로 거절당했고, 자격이 있는 사람일수록(배지를 셀 화풍이 있는
 * 사람일수록) 반드시 실패했다.
 *
 * <p>같이 고친 것: 화풍 칩이 <b>사실상 아무도 안 걸렀고</b>(그 화풍 작품 1장이면 통과),
 * 추천은 화풍과 무관하게 세고 있었으며, 대표작은 「가르치는 스타일에서만」이라 적어 두고
 * 전 화풍에서 골랐다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class MentorProfileApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private ArtworkImageUrlResolver imageUrlResolver;

	/** 두 화풍 모두 자격이 있다 */
	private long bothId;
	/** 화풍 A 에만 자격이 있다. B 에는 한 장뿐 */
	private long onlyAId;
	private long viewerId;

	private long styleA;
	private long styleB;

	@BeforeEach
	void seed() {
		List<Long> styles = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' AND active = true"
				+ " ORDER BY id LIMIT 2").query(Long.class).list();
		styleA = styles.get(0);
		styleB = styles.get(1);

		viewerId = insertUser("vw");
		bothId = insertUser("bo");
		onlyAId = insertUser("oa");

		when(imageUrlResolver.resolve(anyString())).thenReturn("https://signed.example/x");

		for (int i = 0; i < 3; i++) {
			work(bothId, styleA, 1500 - i);
			work(bothId, styleB, 1400 - i);
			work(onlyAId, styleA, 1300 - i);
		}
		/* **자격 없는 화풍의 더 잘난 작품.** 대표작을 전 화풍에서 고르면 이게 1번으로
		   걸린다 — 수채화 멘토의 대표작 자리에 픽셀아트가 서는 모양이다 */
		long loudWork = work(onlyAId, styleB, 1900);

		// 보는 사람이 A 화풍에서 이 사람 작품을 한 번 골랐다 → 추천 근거
		long pickedInA = work(bothId, styleA, 1200);
		vote(viewerId, styleA, pickedInA, loudWork);
	}

	@AfterEach
	void cleanUp() {
		for (long id : List.of(viewerId, bothId, onlyAId)) {
			jdbc.sql("DELETE FROM votes WHERE voter_id = :id"
					+ " OR artwork_a_id IN (SELECT id FROM artworks WHERE creator_id = :id)"
					+ " OR artwork_b_id IN (SELECT id FROM artworks WHERE creator_id = :id)")
					.param("id", id).update();
		}
		jdbc.sql("DELETE FROM play_sessions WHERE user_id = :id").param("id", viewerId).update();
		for (long id : List.of(viewerId, bothId, onlyAId)) {
			jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id IN"
					+ " (SELECT id FROM artworks WHERE creator_id = :id)").param("id", id).update();
			jdbc.sql("DELETE FROM artwork_tags WHERE artwork_id IN"
					+ " (SELECT id FROM artworks WHERE creator_id = :id)").param("id", id).update();
			jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", id).update();
		}
	}

	/**
	 * <b>이 변경의 전부다.</b> 목록에 뜬 사람의 프로필이 열려야 한다.
	 *
	 * <p>전에는 여기서 400 이 났다 — 배지를 세려고 월별 랭킹에 {@code limit=100} 을 물었는데
	 * 랭킹이 받는 최대치가 50 이었다.
	 */
	@Test
	void opensTheProfileOfSomeoneWhoIsInTheList() throws Exception {
		mockMvc.perform(get("/api/mentors").with(authentication(actor(viewerId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath(itemById(onlyAId)).exists());

		mockMvc.perform(get("/api/mentors/" + onlyAId).with(authentication(actor(viewerId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.userId").value(String.valueOf(onlyAId)))
				// 배지는 봉인된 시즌이 없어서 0 이다. 0 인 것과 못 세는 것은 다르다
				.andExpect(jsonPath("$.data.credentials[0].badges").value(0));
	}

	/** 자격이 있는 화풍만 자격 줄에 뜬다. A 에만 있는 사람은 한 줄이다 */
	@Test
	void listsOnlyTheStylesWithAStanding() throws Exception {
		mockMvc.perform(get("/api/mentors/" + onlyAId).with(authentication(actor(viewerId))))
				.andExpect(jsonPath("$.data.credentials.length()").value(1))
				.andExpect(jsonPath("$.data.credentials[0].styleId").value(String.valueOf(styleA)));
	}

	/**
	 * 대표작은 <b>가르치는 화풍에서만</b> 고른다.
	 *
	 * <p>{@code onlyA} 의 최고 레이팅 작품은 자격 없는 B 화풍에 있다. 그게 대표작 1번에 서면
	 * 화면에 적힌 「가르치는 스타일에서만 고릅니다」가 거짓말이 된다.
	 */
	@Test
	void picksBestWorksFromTaughtStylesOnly() throws Exception {
		mockMvc.perform(get("/api/mentors/" + onlyAId).with(authentication(actor(viewerId))))
				.andExpect(jsonPath("$.data.bestWorks.length()").value(3))
				.andExpect(jsonPath("$.data.bestWorks[*].styleId",
						Matchers.everyItem(Matchers.is(String.valueOf(styleA)))));
	}

	/** 화풍 칩은 <b>그 화풍에 자격이 있는 사람</b>만 남긴다. 한 장 걸친 사람은 안 남는다 */
	@Test
	void filtersByQualificationNotByASingleWork() throws Exception {
		mockMvc.perform(get("/api/mentors?style=" + styleB).with(authentication(actor(viewerId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath(itemById(bothId)).exists())
				.andExpect(jsonPath(itemById(onlyAId)).doesNotExist());

		mockMvc.perform(get("/api/mentors?style=" + styleA).with(authentication(actor(viewerId))))
				.andExpect(jsonPath(itemById(bothId)).exists())
				.andExpect(jsonPath(itemById(onlyAId)).exists());
	}

	/**
	 * 추천 근거도 화풍을 따라간다.
	 *
	 * <p>안 따라가면 <b>어느 칩을 눌러도 추천이 똑같다.</b> 「수채화 멘토를 찾는 중인데
	 * 픽셀아트에서 네 번 골랐다」는 추천이 된다.
	 */
	@Test
	void countsTheRecommendationReasonWithinTheChosenStyle() throws Exception {
		mockMvc.perform(get("/api/mentors?style=" + styleA).with(authentication(actor(viewerId))))
				.andExpect(jsonPath(field(bothId, "pickedByMe")).value(Matchers.contains(1)));

		mockMvc.perform(get("/api/mentors?style=" + styleB).with(authentication(actor(viewerId))))
				.andExpect(jsonPath(field(bothId, "pickedByMe"))
						.value(Matchers.contains(Matchers.nullValue())));

		// 화풍을 안 고르면 전부 센다
		mockMvc.perform(get("/api/mentors").with(authentication(actor(viewerId))))
				.andExpect(jsonPath("$.data.recommended[?(@.userId == '" + bothId + "')]").exists());
	}

	// ── 거들기 ──────────────────────────────────────────────

	private static String itemById(long userId) {
		return "$.data.items[?(@.userId == '" + userId + "')]";
	}

	private static String field(long userId, String name) {
		return "$.data.items[?(@.userId == '" + userId + "')]." + name;
	}

	/** 20경기를 채운 작품 한 장. 자격 계산에 들어가는 최소 조건이다 */
	private long work(long creatorId, long styleTagId, int points) {
		String key = "works/mentor-profile/" + UUID.randomUUID() + ".png";
		long artworkId = jdbc.sql("INSERT INTO artworks (creator_id, title, status, origin, hidden,"
						+ " image_object_key, image_content_type, image_size_bytes, image_width,"
						+ " image_height, image_sha256_hash, upload_expires_at, upload_completed_at)"
						+ " VALUES (:c, '프로필 점검', 'ACTIVE', 'UPLOADED', false, :k, 'image/png',"
						+ " 1000, 1024, 1024, :h, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id")
				.param("c", creatorId).param("k", key)
				.param("h", String.format("%064x", UUID.randomUUID().hashCode() & 0xffffffffL))
				.query(Long.class).single();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)"
						+ " VALUES (:a, :t, true, 'USER')")
				.param("a", artworkId).param("t", styleTagId).update();
		jdbc.sql("INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses,"
						+ " comparison_count, algorithm_version)"
						+ " VALUES (:a, :r, 20, 0, 20, 'elo-int-v1')")
				.param("a", artworkId).param("r", points * 1000L).update();
		return artworkId;
	}

	/** 투표 한 건. {@code ck_votes_selection} 이 고른 쪽·순번까지 같이 요구한다 */
	private void vote(long voterId, long styleTagId, long selected, long other) {
		long sessionId = jdbc.sql("INSERT INTO play_sessions (session_key, user_id, style_tag_id,"
						+ " mode, status, started_at)"
						+ " VALUES (:k, :u, :s, 'RECENT', 'IN_PROGRESS', CURRENT_TIMESTAMP) RETURNING id")
				.param("k", UUID.randomUUID().toString()).param("u", voterId).param("s", styleTagId)
				.query(Long.class).single();
		jdbc.sql("INSERT INTO votes (play_session_id, voter_id, style_tag_id, artwork_a_id,"
						+ " artwork_b_id, selected_artwork_id, result, pair_token_hash,"
						+ " processing_sequence, voted_at)"
						+ " VALUES (:p, :v, :s, :a, :b, :a, 'SELECTED', :hash,"
						+ " nextval('vote_processing_seq'), :at)")
				.param("p", sessionId).param("v", voterId).param("s", styleTagId)
				.param("a", selected).param("b", other)
				.param("hash", UUID.randomUUID().toString().replace("-", "")
						+ UUID.randomUUID().toString().replace("-", ""))
				.param("at", OffsetDateTime.now())
				.update();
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
