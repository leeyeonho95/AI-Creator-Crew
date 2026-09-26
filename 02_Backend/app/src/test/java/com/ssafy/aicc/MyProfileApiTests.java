package com.ssafy.aicc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * `GET /api/users/me/profile` — 내 프로필(SC-24).
 *
 * <p>화면 스키마(`MyProfileSchema`)는 거의 모든 칸이 <b>필수</b>다. 하나라도 빠지면 zod 가
 * 응답 전체를 버리고 「프로필을 불러오지 못했습니다」가 뜬다. 그래서 값보다 먼저
 * <b>칸이 다 있는지</b>를 단정한다.
 *
 * <p>성적 규칙은 창작자 랭킹(RTG-05)과 같아야 한다 — 프로필의 순위와 랭킹 화면의 순위가
 * 다르면 둘 중 하나는 거짓말이 된다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class MyProfileApiTests {

	/** processing_sequence 와 pair_token_hash 가 UNIQUE 다. 테스트끼리도 겹치면 안 된다. */
	private static final java.util.concurrent.atomic.AtomicLong SEQUENCE =
			new java.util.concurrent.atomic.AtomicLong(System.nanoTime());

	private static final String CANONICAL = "/api/users/me/profile";
	private static final String ALIAS = "/api/me/profile";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long userId;
	private long otherUserId;
	private long styleTagId;

	@BeforeEach
	void seed() {
		userId = insertUser("me");
		otherUserId = insertUser("ot");
		styleTagId = anyStyleTagId();
	}

	@AfterEach
	void cleanUp() {
		// 지우는 순서가 곧 FK 순서다. votes → play_sessions → ratings/tags → artworks → users
		jdbc.sql("DELETE FROM votes WHERE voter_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM play_sessions WHERE user_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id IN ("
						+ " SELECT id FROM artworks WHERE creator_id IN (:a, :b))")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM artwork_tags WHERE artwork_id IN ("
						+ " SELECT id FROM artworks WHERE creator_id IN (:a, :b))")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
	}

	/**
	 * 막 가입한 사람. <b>빈 값이어도 칸은 전부 있어야 한다.</b>
	 * 배열을 null 로 주거나 키를 빼면 화면이 통째로 오류가 된다.
	 */
	@Test
	void fillsEverySlotEvenForAnEmptyAccount() throws Exception {
		mockMvc.perform(profile(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.handle").value("u" + userId))
				.andExpect(jsonPath("$.data.nickname").isString())
				// 컬럼은 있다(V16). 안 올린 사람이라 비어 있는 것이고, 스키마가 nullable 이다.
				.andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.hasKey("profileImage")))
				.andExpect(jsonPath("$.data.profileImage").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.hasKey("topTier")))
				.andExpect(jsonPath("$.data.topTier").value(org.hamcrest.Matchers.nullValue()))
				// 체인을 안 쓰는 테스트 환경이라 **모른다(null)** 다. 0(없다)과 다르다 —
				// 0 으로 내리면 「받은 것 +1,574」 옆에 「잔액 0 T」가 서서 토큰이 사라진 것으로 읽힌다
				.andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.hasKey("tokenBalance")))
				.andExpect(jsonPath("$.data.tokenBalance").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.data.standings").isArray())
				.andExpect(jsonPath("$.data.standings").isEmpty())
				.andExpect(jsonPath("$.data.recentWorks").isArray())
				.andExpect(jsonPath("$.data.recentWorks").isEmpty())
				.andExpect(jsonPath("$.data.activity.comparedPairs").value(0))
				.andExpect(jsonPath("$.data.activity.works").value(0))
				// 멘토링 테이블이 없다. 0 이 맞고, 칸이 사라지면 안 된다.
				.andExpect(jsonPath("$.data.activity.mentoringsAsked").value(0))
				.andExpect(jsonPath("$.data.activity.mentoringsAnswered").value(0))
				.andExpect(jsonPath("$.data.activity.joinedAt").isString());
	}

	/** 작품 수는 내 `ACTIVE` 작품만 센다. 숨긴 것도 내 것이므로 뺀다면 그건 다른 값이다. */
	@Test
	void countsMyActiveWorksAndRecentOnes() throws Exception {
		long visible = insertArtwork(userId, false);
		insertArtwork(userId, true);          // 숨긴 것 — 수에는 들어가고 최근 목록에는 빠진다
		insertArtwork(otherUserId, false);    // 남의 것 — 어디에도 안 들어간다

		mockMvc.perform(profile(userId))
				.andExpect(jsonPath("$.data.activity.works").value(2))
				// 숨긴 작품의 썸네일 주소를 내보내면 그 링크가 그대로 새어 나간다.
				.andExpect(jsonPath("$.data.recentWorks.length()").value(1))
				.andExpect(jsonPath("$.data.recentWorks[0].workId").value(String.valueOf(visible)))
				.andExpect(jsonPath("$.data.recentWorks[0].thumbUrl",
						org.hamcrest.Matchers.startsWith("http")))
				.andExpect(jsonPath("$.data.recentWorks[0].styleId").value(String.valueOf(styleTagId)));
	}

	/** 누적 비교 쌍. 오늘치가 아니라 전부다. */
	@Test
	void countsEveryPairIEverCompared() throws Exception {
		long a = insertArtwork(userId, false);
		long b = insertArtwork(otherUserId, false);
		insertVote(userId, a, b);
		insertVote(userId, a, b);
		insertVote(otherUserId, a, b);        // 남의 투표는 안 센다

		mockMvc.perform(profile(userId))
				.andExpect(jsonPath("$.data.activity.comparedPairs").value(2));
	}

	/**
	 * <b>상위 3작이 있어야 성적이 생긴다</b>(RTG-05). 2작이면 그 스타일은 목록에서 빠진다.
	 * 자격 없는 스타일에 점수를 만들어 주면 랭킹 화면과 숫자가 갈린다.
	 */
	@Test
	void leavesOutStylesWithoutThreeEligibleWorks() throws Exception {
		rated(userId, 1500, 20);
		rated(userId, 1400, 20);

		mockMvc.perform(profile(userId))
				.andExpect(jsonPath("$.data.standings").isEmpty())
				.andExpect(jsonPath("$.data.topTier").value(org.hamcrest.Matchers.nullValue()));

		// 세 번째가 들어오면 성적이 생긴다. 평균 (1500+1400+1300)/3 = 1400 → PLATINUM
		rated(userId, 1300, 20);

		mockMvc.perform(profile(userId))
				.andExpect(jsonPath("$.data.standings.length()").value(1))
				.andExpect(jsonPath("$.data.standings[0].styleId").value(String.valueOf(styleTagId)))
				.andExpect(jsonPath("$.data.standings[0].score").value(1400))
				.andExpect(jsonPath("$.data.standings[0].tier").value("PLATINUM"))
				.andExpect(jsonPath("$.data.standings[0].rank").value(1))
				.andExpect(jsonPath("$.data.standings[0].total").value(1))
				.andExpect(jsonPath("$.data.standings[0].works").value(3))
				// Snapshot 기능 전까지 비교 대상이 없다. 키는 남고 값만 null 이다.
				.andExpect(jsonPath("$.data.standings[0]")
						.value(org.hamcrest.Matchers.hasKey("delta")))
				.andExpect(jsonPath("$.data.standings[0].delta")
						.value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.data.topTier").value("PLATINUM"));
	}

	/** 20경기를 못 채운 작품은 자격이 없다. 세 점이 있어도 성적이 안 생긴다. */
	@Test
	void ignoresWorksBelowTwentyMatches() throws Exception {
		rated(userId, 1800, RatingDisclosure.RANK_ELIGIBLE_FROM - 1);
		rated(userId, 1800, RatingDisclosure.RANK_ELIGIBLE_FROM - 1);
		rated(userId, 1800, RatingDisclosure.RANK_ELIGIBLE_FROM - 1);

		mockMvc.perform(profile(userId))
				.andExpect(jsonPath("$.data.standings").isEmpty());
	}

	/** 순위는 전체 창작자 중 위치다. 내 행만 먼저 거르면 앞에 몇 명이 있는지 알 수 없다. */
	@Test
	void ranksMeAgainstEveryOtherCreator() throws Exception {
		rated(userId, 1200, 20);
		rated(userId, 1200, 20);
		rated(userId, 1200, 20);
		rated(otherUserId, 1600, 20);
		rated(otherUserId, 1600, 20);
		rated(otherUserId, 1600, 20);

		mockMvc.perform(profile(userId))
				.andExpect(jsonPath("$.data.standings[0].rank").value(2))
				.andExpect(jsonPath("$.data.standings[0].total").value(2));
		mockMvc.perform(profile(otherUserId))
				.andExpect(jsonPath("$.data.standings[0].rank").value(1))
				.andExpect(jsonPath("$.data.standings[0].total").value(2));
	}

	/**
	 * 전환기 별칭이 정본과 <b>같은 응답</b>을 줘야 한다.
	 * 다르면 프론트가 경로를 옮기는 순간 화면이 바뀐다.
	 */
	@Test
	void servesTheSameBodyOnTheTransitionalAlias() throws Exception {
		insertArtwork(userId, false);

		String canonical = mockMvc.perform(profile(userId))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		String alias = mockMvc.perform(get(ALIAS).with(authentication(actor(userId))))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		// 이미지 주소의 서명(X-Amz-Date·Signature)은 요청마다 초 단위로 달라진다. 서명 쿼리를 떼고 비교한다
		org.skyscreamer.jsonassert.JSONAssert.assertEquals(unsigned(canonical), unsigned(alias), true);
	}

	@Test
	void requiresAuthenticationOnBothPaths() throws Exception {
		mockMvc.perform(get(CANONICAL))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
		mockMvc.perform(get(ALIAS))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	private static String unsigned(String body) {
		return body.replaceAll("\\?X-Amz-[^\"]*", "");
	}

	private MockHttpServletRequestBuilder profile(long actorId) {
		return get(CANONICAL).with(authentication(actor(actorId)));
	}

	/** 자격 있는 작품 한 점. 스타일은 전부 같은 것을 쓴다. */
	private void rated(long creatorId, int ratingPoints, int matchCount) {
		long artworkId = insertArtwork(creatorId, false);
		// wins + losses = comparison_count 가 제약이다. 승패를 쪼개 맞춘다.
		jdbc.sql("INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses, comparison_count,"
						+ " algorithm_version) VALUES (:artworkId, :ratingMilli, :wins, :losses, :count,"
						+ " 'elo-int-v1')")
				.param("artworkId", artworkId)
				.param("ratingMilli", ratingPoints * 1000L)
				.param("wins", matchCount)
				.param("losses", 0)
				.param("count", matchCount)
				.update();
	}

	private long insertArtwork(long creatorId, boolean hidden) {
		String objectKey = "works/profile-test/" + UUID.randomUUID() + ".png";
		long artworkId = jdbc.sql("INSERT INTO artworks (creator_id, title, status, origin, hidden, hidden_at,"
						+ " image_object_key, image_content_type, image_size_bytes, image_width, image_height,"
						+ " image_sha256_hash, upload_expires_at, upload_completed_at) VALUES (:creatorId,"
						+ " '프로필 점검', 'ACTIVE', 'UPLOADED', :hidden,"
						+ " CASE WHEN :hidden THEN CURRENT_TIMESTAMP ELSE NULL END, :objectKey, 'image/png',"
						+ " 1000, 1024, 1024, :hash, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id")
				.param("creatorId", creatorId)
				.param("hidden", hidden)
				.param("objectKey", objectKey)
				.param("hash", String.format("%064x", objectKey.hashCode() & 0xffffffffL))
				.query(Long.class).single();
		// 대표 스타일이 없으면 최근 작품·성적 질의가 이 작품을 못 본다.
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source) VALUES (:a, :t, true, 'USER')")
				.param("a", artworkId).param("t", styleTagId).update();
		return artworkId;
	}

	private void insertVote(long voterId, long artworkA, long artworkB) {
		long sessionId = jdbc.sql("INSERT INTO play_sessions (session_key, user_id, style_tag_id, mode,"
						+ " target_pairs, started_at) VALUES (:key, :userId, :styleTagId, 'RECOMMENDED', 1,"
						+ " CURRENT_TIMESTAMP) RETURNING id")
				.param("key", UUID.randomUUID().toString())
				.param("userId", voterId).param("styleTagId", styleTagId)
				.query(Long.class).single();
		// result 는 'SELECTED' | 'SKIPPED' 다(ck_votes_result). SELECTED 면
		// selected_artwork_id 와 processing_sequence 가 둘 다 있어야 한다(ck_votes_selection).
		long sequence = SEQUENCE.incrementAndGet();
		jdbc.sql("INSERT INTO votes (play_session_id, voter_id, style_tag_id, artwork_a_id, artwork_b_id,"
						+ " selected_artwork_id, result, pair_token_hash, processing_sequence, voted_at)"
						+ " VALUES (:s, :v, :t, :a, :b, :a, 'SELECTED', :hash, :sequence, CURRENT_TIMESTAMP)")
				.param("s", sessionId).param("v", voterId).param("t", styleTagId)
				.param("a", artworkA).param("b", artworkB)
				.param("hash", String.format("%064x", sequence))
				.param("sequence", sequence)
				.update();
	}

	/** 스타일 태그는 마이그레이션이 심어 둔 것을 쓴다. 새로 만들면 카탈로그 개수 단정이 깨진다. */
	private long anyStyleTagId() {
		return jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1")
				.query(Long.class).single();
	}

	private long insertUser(String prefix) {
		return jdbc.sql("INSERT INTO users (nickname) VALUES (:nickname) RETURNING id")
				.param("nickname", prefix + "-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
	}

	private UsernamePasswordAuthenticationToken actor(long id) {
		TokenSubject subject = new TokenSubject(id, UserRole.USER, UserStatus.ACTIVE);
		return new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
