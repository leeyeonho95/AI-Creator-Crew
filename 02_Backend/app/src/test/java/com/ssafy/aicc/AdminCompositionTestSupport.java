package com.ssafy.aicc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 관리자 조회 조립(결정 #37 §3)의 공통 준비. 한 사람에게 작품 2개, 골드 투표 2개(하나 통과), 검토 제재를 건다.
 * 같은 프로세스 조립·원격 조립·일부 장애가 같은 데이터로 확인한다.
 */
abstract class AdminCompositionTestSupport {

	static final AtomicLong SEQUENCE = new AtomicLong(System.nanoTime() % 1_000_000_000L);

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcClient jdbc;

	long userId;
	long adminId;
	String handle;
	long styleId;
	List<Long> artworks;

	@BeforeEach
	void seedAdminComposition() {
		String suffix = UUID.randomUUID().toString().substring(0, 6);
		handle = "ac" + suffix;
		userId = jdbc.sql("INSERT INTO users (nickname, handle) VALUES (:n, :h) RETURNING id")
				.param("n", "ac" + suffix).param("h", handle).query(Long.class).single();
		adminId = jdbc.sql("INSERT INTO users (nickname, role) VALUES (:n, 'ADMIN') RETURNING id")
				.param("n", "aa" + suffix).query(Long.class).single();
		styleId = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1").query(Long.class).single();
		long high = EvaluationFixtures.insertActiveArtwork(jdbc, userId, styleId);
		long low = EvaluationFixtures.insertActiveArtwork(jdbc, userId, styleId);
		artworks = List.of(high, low);
		EvaluationFixtures.insertRating(jdbc, high, 1_600_000, 5, 1);
		EvaluationFixtures.insertRating(jdbc, low, 1_100_000, 1, 5);
		long session = jdbc.sql("INSERT INTO play_sessions (session_key, user_id, style_tag_id, mode, target_pairs,"
						+ " started_at) VALUES (:key, :user, :style, 'RECOMMENDED', 10, CURRENT_TIMESTAMP) RETURNING id")
				.param("key", UUID.randomUUID().toString()).param("user", userId).param("style", styleId)
				.query(Long.class).single();
		vote(session, high, low, high, 1000);  // 높은 쪽을 골랐다 — 통과
		vote(session, high, low, low, 3000);   // 낮은 쪽 — 실패
		jdbc.sql("INSERT INTO user_sanctions (user_id, status, note, decided_by) VALUES (:user, 'REVIEW', '반복 패턴', :admin)")
				.param("user", userId).param("admin", adminId).update();
	}

	@AfterEach
	void cleanUpAdminComposition() {
		jdbc.sql("DELETE FROM votes WHERE voter_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM play_sessions WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id IN (:ids)").param("ids", artworks).update();
		jdbc.sql("DELETE FROM artwork_tags WHERE artwork_id IN (:ids)").param("ids", artworks).update();
		jdbc.sql("DELETE FROM artworks WHERE id IN (:ids)").param("ids", artworks).update();
		jdbc.sql("DELETE FROM identity.user_sanctions WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("UPDATE tags SET active = true WHERE id = :id").param("id", styleId).update();
	}

	/** 회원 한 줄에 Identity(상태·근거)·Artwork(작품 수)·Evaluation(투표·통과율·쌍당 초)이 모인다 */
	void assertUserRowIsComposed() throws Exception {
		mockMvc.perform(get("/api/admin/users").param("q", handle).with(authentication(admin())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].handle").value(handle))
				.andExpect(jsonPath("$.data.items[0].status").value("REVIEW"))
				.andExpect(jsonPath("$.data.items[0].note").value("반복 패턴"))
				.andExpect(jsonPath("$.data.items[0].works").value(2))
				.andExpect(jsonPath("$.data.items[0].votes").value(2))
				.andExpect(jsonPath("$.data.items[0].goldPassRate").value(0.5))
				.andExpect(jsonPath("$.data.items[0].secPerPair").value(2.0))
				.andExpect(jsonPath("$.data.unavailable").isEmpty())
				.andExpect(jsonPath("$.data.items[0].unavailable").isEmpty());
		mockMvc.perform(get("/api/admin/users").param("q", handle).param("filter", "suspended")
						.with(authentication(admin())))
				.andExpect(jsonPath("$.data.total").value(0));
		// 조각이 받지 않는 긴 검색어도 두 모드 모두 빈 목록이다(옛 SQL 과 같다)
		mockMvc.perform(get("/api/admin/users").param("q", "x".repeat(101)).with(authentication(admin())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.total").value(0));
	}

	/** 대시보드의 칸이 모두 채워지고 제재 목록에 방금 건 사람이 보인다 */
	void assertDashboardIsComposed() throws Exception {
		mockMvc.perform(get("/api/admin/dashboard").with(authentication(admin())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.today.uploads").value(Matchers.greaterThanOrEqualTo(2)))
				.andExpect(jsonPath("$.data.today.sessions").value(Matchers.greaterThanOrEqualTo(1)))
				.andExpect(jsonPath("$.data.abuse[?(@.handle == '" + handle + "')].status").value(Matchers.contains("REVIEW")))
				.andExpect(jsonPath("$.data.styles[?(@.styleId == '" + styleId + "')].matches")
						.value(Matchers.contains(Matchers.greaterThanOrEqualTo(2))))
				.andExpect(jsonPath("$.data.unavailable").isEmpty());
	}

	/** 화풍 켜고 끄기는 Artwork 소유 쓰기다. 응답은 방금 바꾼 한 줄이고, 화풍이 아니면 404 */
	void assertStyleToggleGoesThroughArtwork() throws Exception {
		mockMvc.perform(post("/api/admin/styles/{id}/active", styleId).with(authentication(admin())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{\"isActive\":false}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.isActive").value(false))
				.andExpect(jsonPath("$.data.works").value(Matchers.greaterThanOrEqualTo(2)));
		mockMvc.perform(post("/api/admin/styles/{id}/active", 987_654_321L).with(authentication(admin())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{\"isActive\":true}"))
				.andExpect(status().isNotFound());
	}

	UsernamePasswordAuthenticationToken admin() {
		return new UsernamePasswordAuthenticationToken(new AdminArtworkReviewApiTests.TestPrincipal(adminId), null,
				List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
	}

	private void vote(long session, long a, long b, long selected, int responseMs) {
		jdbc.sql("INSERT INTO votes (play_session_id, voter_id, style_tag_id, artwork_a_id, artwork_b_id,"
						+ " selected_artwork_id, result, pair_token_hash, processing_sequence, response_time_ms, gold_standard,"
						+ " voted_at) VALUES (:s, :voter, :style, :a, :b, :sel, 'SELECTED', :token, :seq, :ms, true,"
						+ " CURRENT_TIMESTAMP)")
				.param("s", session).param("voter", userId).param("style", styleId).param("a", a).param("b", b)
				.param("sel", selected).param("token", EvaluationFixtures.hexToken())
				.param("seq", SEQUENCE.incrementAndGet()).param("ms", responseMs).update();
	}

	static int freePort() {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		} catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
