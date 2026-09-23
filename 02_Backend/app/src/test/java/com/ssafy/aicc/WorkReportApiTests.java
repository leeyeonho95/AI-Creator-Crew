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
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * 작품 성적 리포트(SC-14 · 문서 §6.7).
 *
 * <p>화면은 진작 다 짜여 있었는데 <b>서버에 이 경로가 없어서</b> 「성적을 가져오지 못했습니다」만
 * 떴다. 404 였지 고장이 아니었다.
 *
 * <p>씨앗은 20경기다 — 「밤」 태그에 8전 8패, 「낮」 태그에 12전 2패. 약점·강점 판정이
 * 신뢰구간으로 갈리는지 보려고 일부러 한쪽으로 몰아 뒀다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class WorkReportApiTests {

	/** 밀리 단위. 레이팅 1점이 1000이다 */
	private static final long MILLI = 1_000L;
	private static final long MY_RATING = 1_000 * MILLI;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private ArtworkImageUrlResolver imageUrlResolver;

	private long ownerId;
	private long strangerId;
	private long rivalId;

	private long myWorkId;
	private long freshWorkId;
	private long styleTagId;

	@BeforeEach
	void seed() {
		when(imageUrlResolver.resolve(anyString())).thenReturn("https://signed.example/x");

		styleTagId = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' AND active = true"
				+ " ORDER BY id LIMIT 1").query(Long.class).single();
		long nightTag = hashtag("밤");
		long dayTag = hashtag("낮");

		ownerId = insertUser("ow");
		strangerId = insertUser("st");
		rivalId = insertUser("rv");

		myWorkId = work(ownerId, null, false);
		freshWorkId = work(ownerId, null, false);

		/* 「밤」 상대 둘에게 8전 8패. 하나는 다섯 번(천적), 하나는 세 번 붙었다.
		   레이팅 차를 달리 둬서 구간(below/near)도 같이 확인한다 */
		long nightBully = work(rivalId, nightTag, false);
		long nightRival = work(rivalId, nightTag, false);
		for (int i = 0; i < 5; i++) {
			match(myWorkId, nightBully, false, MY_RATING - 300 * MILLI);
		}
		for (int i = 0; i < 3; i++) {
			match(myWorkId, nightRival, false, MY_RATING);
		}

		/* 「낮」 상대 둘에게 12전 10승 2패. 진 둘은 나보다 300 높은 상대다 */
		long dayA = work(rivalId, dayTag, false);
		long dayB = work(rivalId, dayTag, true);
		for (int i = 0; i < 5; i++) {
			match(myWorkId, dayA, true, MY_RATING);
		}
		match(myWorkId, dayA, false, MY_RATING + 300 * MILLI);
		for (int i = 0; i < 5; i++) {
			match(myWorkId, dayB, true, MY_RATING);
		}
		match(myWorkId, dayB, false, MY_RATING + 300 * MILLI);

		rate(myWorkId, MY_RATING, 10, 10);
		// 갓 올린 작품. 분석은 없고 추이만 있어야 한다
		rate(freshWorkId, 1_010 * MILLI, 1, 0);
		match(freshWorkId, nightBully, true, MY_RATING);
	}

	@AfterEach
	void cleanUp() {
		for (long id : List.of(ownerId, strangerId, rivalId)) {
			jdbc.sql("DELETE FROM rating_history WHERE artwork_id IN"
					+ " (SELECT id FROM artworks WHERE creator_id = :id)").param("id", id).update();
		}
		for (long id : List.of(ownerId, strangerId, rivalId)) {
			jdbc.sql("DELETE FROM votes WHERE voter_id = :id"
					+ " OR artwork_a_id IN (SELECT id FROM artworks WHERE creator_id = :id)"
					+ " OR artwork_b_id IN (SELECT id FROM artworks WHERE creator_id = :id)")
					.param("id", id).update();
		}
		jdbc.sql("DELETE FROM play_sessions WHERE user_id = :id").param("id", strangerId).update();
		for (long id : List.of(ownerId, strangerId, rivalId)) {
			jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id IN"
					+ " (SELECT id FROM artworks WHERE creator_id = :id)").param("id", id).update();
			jdbc.sql("DELETE FROM artwork_tags WHERE artwork_id IN"
					+ " (SELECT id FROM artworks WHERE creator_id = :id)").param("id", id).update();
			jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", id).update();
		}
	}

	/** <b>경로가 선다.</b> 전에는 404 라 화면이 「성적을 가져오지 못했습니다」만 그렸다 */
	@Test
	void servesTheReportForMyOwnWork() throws Exception {
		mockMvc.perform(get(url(myWorkId)).with(authentication(actor(ownerId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.workId").value(String.valueOf(myWorkId)))
				.andExpect(jsonPath("$.data.styleId").value(String.valueOf(styleTagId)))
				.andExpect(jsonPath("$.data.matchCount").value(20))
				.andExpect(jsonPath("$.data.wins").value(10))
				.andExpect(jsonPath("$.data.losses").value(10))
				.andExpect(jsonPath("$.data.analyzed").value(true))
				.andExpect(jsonPath("$.data.matchesNeeded").value(0))
				// 20~49경기는 「표본이 적어 참고용」이다
				.andExpect(jsonPath("$.data.lowSample").value(true));
	}

	/** 추이는 경기마다 한 점. 가로축이 <b>시간</b>이라 시각이 같이 와야 한다 */
	@Test
	void plotsOnePointPerMatchWithTheTimeItWasPlayed() throws Exception {
		mockMvc.perform(get(url(myWorkId)).with(authentication(actor(ownerId))))
				.andExpect(jsonPath("$.data.trend.length()").value(20))
				.andExpect(jsonPath("$.data.trend[0].at").isString())
				.andExpect(jsonPath("$.data.trend[0].rating").isNumber());
	}

	/**
	 * 강약은 <b>신뢰구간</b>으로 가른다.
	 *
	 * <p>「밤」은 8전 8패라 패율 구간 하한이 전체 패율(0.5)보다 확실히 위다. 「낮」은 12전 2패라
	 * 상한이 확실히 아래다. 리프트만 봤으면 표본 셋짜리 태그도 같이 올라온다.
	 */
	@Test
	void judgesStrengthAndWeaknessByConfidenceInterval() throws Exception {
		mockMvc.perform(get(url(myWorkId)).with(authentication(actor(ownerId))))
				.andExpect(jsonPath("$.data.weaknesses[*].tag", Matchers.hasItem("밤")))
				.andExpect(jsonPath("$.data.weaknesses[?(@.tag == '밤')].losses",
						Matchers.contains(8)))
				.andExpect(jsonPath("$.data.strengths[*].tag", Matchers.hasItem("낮")))
				.andExpect(jsonPath("$.data.weaknesses[*].tag",
						Matchers.not(Matchers.hasItem("낮"))));
	}

	/** 천적은 세 번 이상 붙어서 더 많이 진 상대다. 두 판 지고 천적이라 할 수 없다 */
	@Test
	void namesOnlyOpponentsMetAtLeastThreeTimes() throws Exception {
		mockMvc.perform(get(url(myWorkId)).with(authentication(actor(ownerId))))
				.andExpect(jsonPath("$.data.nemeses.length()").value(2))
				.andExpect(jsonPath("$.data.nemeses[0].met").value(5))
				.andExpect(jsonPath("$.data.nemeses[0].lost").value(5));
	}

	/**
	 * 구간과 접전은 <b>그때의 레이팅</b>으로 센다.
	 *
	 * <p>지금 값으로 과거를 말하면 안 된다 — 「나보다 300 낮은 상대에게 졌다」는 그 경기 시점의
	 * 이야기다. 아래 5 · 비슷 3 · 위 2 로 심었다.
	 */
	@Test
	void splitsLossesByTheRatingGapAtMatchTime() throws Exception {
		mockMvc.perform(get(url(myWorkId)).with(authentication(actor(ownerId))))
				.andExpect(jsonPath("$.data.bands.below").value(5))
				.andExpect(jsonPath("$.data.bands.near").value(3))
				.andExpect(jsonPath("$.data.bands.above").value(2))
				// 레이팅이 같은 상대에게 진 셋이 접전이다
				.andExpect(jsonPath("$.data.closeLosses.count").value(3));
	}

	/** 숨긴 상대는 <b>썸네일이 없다.</b> 전적은 남긴다 — 숨긴 뜻이 남의 리포트에서 뚫리면 안 된다 */
	@Test
	void hidesTheThumbnailOfAHiddenOpponent() throws Exception {
		mockMvc.perform(get(url(myWorkId)).with(authentication(actor(ownerId))))
				.andExpect(jsonPath("$.data.head2head.length()").value(4))
				.andExpect(jsonPath("$.data.head2head[?(@.thumbUrl == null)].lost",
						Matchers.contains(1)));
	}

	/**
	 * 20경기를 못 채우면 분석을 안 준다. <b>추이는 준다</b> — 「오르고 있다」는 표본과 상관없다.
	 */
	@Test
	void withholdsTheAnalysisUntilTwentyMatches() throws Exception {
		mockMvc.perform(get(url(freshWorkId)).with(authentication(actor(ownerId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.analyzed").value(false))
				.andExpect(jsonPath("$.data.matchesNeeded").value(RatingDisclosure.RANK_ELIGIBLE_FROM - 1))
				// 10경기 미만은 레이팅 자체를 안 준다 (RatingDisclosure)
				.andExpect(jsonPath("$.data.rating").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.data.weaknesses.length()").value(0))
				.andExpect(jsonPath("$.data.head2head.length()").value(0))
				.andExpect(jsonPath("$.data.trend.length()").value(1));
	}

	/** 남의 작품은 <b>없는 것처럼</b> 답한다. 403 이면 그 번호가 있다는 사실이 샌다 */
	@Test
	void answersNotFoundForSomeoneElsesWork() throws Exception {
		mockMvc.perform(get(url(myWorkId)).with(authentication(actor(strangerId))))
				.andExpect(status().isNotFound());
	}

	// ── 거들기 ──────────────────────────────────────────────

	private static String url(long workId) {
		return "/api/users/me/works/" + workId + "/report";
	}

	private long hashtag(String name) {
		String code = "rpt-" + UUID.randomUUID().toString().substring(0, 8);
		return jdbc.sql("INSERT INTO tags (category, code, display_name)"
						+ " VALUES ('HASHTAG', :c, :n) RETURNING id")
				.param("c", code).param("n", name)
				.query(Long.class).single();
	}

	private long work(long creatorId, Long hashtagId, boolean hidden) {
		String key = "works/report/" + UUID.randomUUID() + ".png";
		// hidden 이면 hidden_at 도 있어야 한다 (ck_artworks_hidden_at)
		long artworkId = jdbc.sql("INSERT INTO artworks (creator_id, title, status, origin, hidden,"
						+ " hidden_at, image_object_key, image_content_type, image_size_bytes,"
						+ " image_width, image_height, image_sha256_hash, upload_expires_at,"
						+ " upload_completed_at)"
						+ " VALUES (:c, '리포트 점검', 'ACTIVE', 'UPLOADED', :h,"
						+ " CASE WHEN :h THEN CURRENT_TIMESTAMP END, :k, 'image/png',"
						+ " 1000, 1024, 1024, :s, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id")
				.param("c", creatorId).param("k", key).param("h", hidden)
				.param("s", String.format("%064x", UUID.randomUUID().hashCode() & 0xffffffffL))
				.query(Long.class).single();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)"
						+ " VALUES (:a, :t, true, 'USER')")
				.param("a", artworkId).param("t", styleTagId).update();
		if (hashtagId != null) {
			jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)"
							+ " VALUES (:a, :t, false, 'USER')")
					.param("a", artworkId).param("t", hashtagId).update();
		}
		return artworkId;
	}

	private void rate(long artworkId, long ratingMilli, long wins, long losses) {
		jdbc.sql("INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses,"
						+ " comparison_count, algorithm_version)"
						+ " VALUES (:a, :r, :w, :l, :c, 'elo-int-v1')")
				.param("a", artworkId).param("r", ratingMilli)
				.param("w", wins).param("l", losses).param("c", wins + losses).update();
	}

	/**
	 * 경기 한 판. 투표 한 줄과 {@code rating_history} 두 줄을 남긴다.
	 *
	 * @param oppBefore 그 경기 직전 상대 레이팅. 내 쪽은 늘 {@value #MY_RATING} 이다
	 */
	private void match(long mine, long opponent, boolean iWon, long oppBefore) {
		long sequence = jdbc.sql("SELECT nextval('vote_processing_seq')")
				.query(Long.class).single();
		long sessionId = jdbc.sql("INSERT INTO play_sessions (session_key, user_id, style_tag_id,"
						+ " mode, status, started_at)"
						+ " VALUES (:k, :u, :s, 'RECENT', 'IN_PROGRESS', CURRENT_TIMESTAMP) RETURNING id")
				.param("k", UUID.randomUUID().toString()).param("u", strangerId)
				.param("s", styleTagId).query(Long.class).single();

		long voteId = jdbc.sql("INSERT INTO votes (play_session_id, voter_id, style_tag_id,"
						+ " artwork_a_id, artwork_b_id, selected_artwork_id, result, pair_token_hash,"
						+ " processing_sequence, voted_at)"
						+ " VALUES (:p, :v, :s, :a, :b, :sel, 'SELECTED', :hash, :seq, :at) RETURNING id")
				.param("p", sessionId).param("v", strangerId).param("s", styleTagId)
				.param("a", mine).param("b", opponent)
				.param("sel", iWon ? mine : opponent)
				.param("hash", UUID.randomUUID().toString().replace("-", "")
						+ UUID.randomUUID().toString().replace("-", ""))
				.param("seq", sequence).param("at", OffsetDateTime.now())
				.query(Long.class).single();

		history(voteId, mine, MY_RATING, iWon, sequence);
		history(voteId, opponent, oppBefore, !iWon, sequence);
	}

	private void history(long voteId, long artworkId, long before, boolean won, long sequence) {
		long delta = (won ? 10L : -10L) * MILLI;
		jdbc.sql("INSERT INTO rating_history (vote_id, artwork_id, rating_before_milli,"
						+ " rating_after_milli, rating_delta_milli, outcome, k_factor_milli,"
						+ " match_count_before, algorithm_version, processing_sequence)"
						+ " VALUES (:v, :a, :b, :af, :d, :o, 32000, 0, 'elo-int-v1', :seq)")
				.param("v", voteId).param("a", artworkId).param("b", before)
				.param("af", before + delta).param("d", delta)
				.param("o", won ? "WIN" : "LOSS").param("seq", sequence).update();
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
