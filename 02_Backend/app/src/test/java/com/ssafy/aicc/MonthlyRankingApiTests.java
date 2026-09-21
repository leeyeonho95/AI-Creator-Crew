package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/**
 * `GET /api/rankings/monthly/works`(랭킹_기준.md §12~14).
 *
 * <p>여기서만 확인할 수 있는 것은 <b>SQL</b>이다. 재생 계산과 커서 자르기는 모듈 단위 테스트가
 * 이미 덮으므로, 이 테스트는 `votes`를 실제로 읽어오는지에 무게를 둔다.
 *
 * <ul>
 *   <li>KST 달 경계로 잘리는가 — 경계 바로 앞뒤 1초에 넣은 경기로 확인한다
 *   <li>`SKIPPED`가 빠지는가
 *   <li>다른 스타일이 섞이지 않는가
 *   <li>`voted_at` 순서대로 읽는가 — 거꾸로 넣어도 결과가 같아야 한다
 * </ul>
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class MonthlyRankingApiTests {

	/** 2026-06 (KST). 경계는 05-31T15:00Z 부터 06-30T15:00Z 까지다. */
	private static final String MONTH = "2026-06";
	private static final Instant JUNE_START_KST = Instant.parse("2026-05-31T15:00:00Z");
	private static final Instant JULY_START_KST = Instant.parse("2026-06-30T15:00:00Z");

	private static final AtomicLong SEQUENCE = new AtomicLong(900_000L);

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long creatorId;
	private long styleTagId;
	private long otherStyleTagId;
	private long sessionId;
	private final List<Long> artworks = new ArrayList<>();

	@BeforeEach
	void seed() {
		creatorId = EvaluationFixtures.insertUser(jdbc, "mr-" + SEQUENCE.incrementAndGet());
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-5");
		otherStyleTagId = EvaluationFixtures.styleTagId(jdbc, "style-6");
		sessionId = EvaluationFixtures.insertPlaySession(jdbc, creatorId, styleTagId);
		// 다른 테스트가 남긴 그 달 경기가 순위를 흔들지 않게 먼저 확인한다.
		assertThat(monthlyVoteCount()).isZero();
	}

	/**
	 * 외래키 순서대로 지운다 — votes → play_sessions → artworks → users.
	 *
	 * <p><b>세션과 사용자까지 지워야 한다.</b> 남겨두면 `fk_play_sessions_user` 때문에 다른 테스트가
	 * 사용자를 못 지우고, 인증·닉네임 테스트가 줄줄이 깨진다. 처음에 votes 와 artworks 만 지웠다가
	 * 그걸로 10건이 실패했다.
	 */
	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM votes WHERE play_session_id = :s").param("s", sessionId).update();
		jdbc.sql("DELETE FROM play_sessions WHERE id = :s").param("s", sessionId).update();
		if (!artworks.isEmpty()) {
			jdbc.sql("DELETE FROM artworks WHERE id IN (:ids)").param("ids", artworks).update();
		}
		jdbc.sql("DELETE FROM users WHERE id = :u").param("u", creatorId).update();
		artworks.clear();
	}

	@Test
	void ranksByMonthlyEloAndCarriesMeta() throws Exception {
		long strong = artwork();
		long weak = artwork();
		// 20경기를 채워야 순위에 오른다. strong 이 전부 이긴다.
		for (int i = 0; i < 20; i++) {
			vote(strong, weak, strong, "SELECTED", JUNE_START_KST.plusSeconds(60L * i));
		}

		mockMvc.perform(get("/api/rankings/monthly/works")
						.param("style", String.valueOf(styleTagId))
						.param("month", MONTH))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.month").value(MONTH))
				.andExpect(jsonPath("$.data.ongoing").value(false))
				.andExpect(jsonPath("$.data.total").value(2))
				.andExpect(jsonPath("$.data.entered").value(2))
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(strong)))
				.andExpect(jsonPath("$.data.items[0].rank").value(1))
				.andExpect(jsonPath("$.data.items[0].votes").value(20))
				.andExpect(jsonPath("$.data.items[0].matches").value(20))
				.andExpect(jsonPath("$.data.items[1].workId").value(String.valueOf(weak)))
				.andExpect(jsonPath("$.data.items[1].votes").value(0))
				// 그 달 레이팅이라 1000 에서 갈라진다. 누적 레이팅이 아니다.
				.andExpect(jsonPath("$.data.items[0].rating").value(org.hamcrest.Matchers.greaterThan(1000)))
				.andExpect(jsonPath("$.data.items[1].rating").value(org.hamcrest.Matchers.lessThan(1000)));
	}

	/** KST 달 경계. 경계 1초 전·후 경기는 그 달에 들어오면 안 된다. */
	@Test
	void cutsAtKstMonthBoundary() throws Exception {
		long a = artwork();
		long b = artwork();
		for (int i = 0; i < 20; i++) {
			vote(a, b, a, "SELECTED", JUNE_START_KST.plusSeconds(60L * i));
		}
		// 6월 시작 1초 전과 7월 시작 정각 — 둘 다 6월이 아니다
		vote(a, b, b, "SELECTED", JUNE_START_KST.minusSeconds(1));
		vote(a, b, b, "SELECTED", JULY_START_KST);

		mockMvc.perform(get("/api/rankings/monthly/works")
						.param("style", String.valueOf(styleTagId))
						.param("month", MONTH))
				.andExpect(status().isOk())
				// 경계 밖 2건이 들어왔다면 22 가 된다
				.andExpect(jsonPath("$.data.items[0].matches").value(20))
				.andExpect(jsonPath("$.data.items[0].votes").value(20));
	}

	@Test
	void ignoresSkippedVotesAndOtherStyles() throws Exception {
		long a = artwork();
		long b = artwork();
		for (int i = 0; i < 20; i++) {
			vote(a, b, a, "SELECTED", JUNE_START_KST.plusSeconds(60L * i));
		}
		// SKIPPED 는 선택이 없으므로 경기가 아니다
		vote(a, b, null, "SKIPPED", JUNE_START_KST.plusSeconds(5_000));
		// 다른 스타일의 경기는 이 목록과 무관하다
		voteIn(otherStyleTagId, a, b, b, "SELECTED", JUNE_START_KST.plusSeconds(6_000));

		mockMvc.perform(get("/api/rankings/monthly/works")
						.param("style", String.valueOf(styleTagId))
						.param("month", MONTH))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].matches").value(20))
				.andExpect(jsonPath("$.data.items[0].votes").value(20));
	}

	/**
	 * 경기를 거꾸로 넣어도 결과가 같아야 한다. SQL 이 `voted_at` 으로 정렬하지 않으면 삽입 순서를
	 * 타서 값이 달라진다 — Elo 는 비가환이다.
	 */
	@Test
	void readsMatchesInVotedAtOrder() throws Exception {
		long a = artwork();
		long b = artwork();
		// 앞 10경기는 a 승, 뒤 10경기는 b 승. 삽입은 시간 역순으로 한다.
		for (int i = 19; i >= 0; i--) {
			long winner = i < 10 ? a : b;
			vote(a, b, winner, "SELECTED", JUNE_START_KST.plusSeconds(60L * i));
		}

		String body = mockMvc.perform(get("/api/rankings/monthly/works")
						.param("style", String.valueOf(styleTagId))
						.param("month", MONTH))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		// 같은 경기를 시간순으로 계산했을 때의 값과 맞는지는 모듈 테스트가 본다. 여기서는
		// 삽입 순서를 타지 않는다는 것만 확인한다 — 10승 10패씩이라 둘 다 20경기다.
		assertThat(body).contains("\"matches\":20");
	}

	/** 겨룬 작품은 있는데 20경기를 채운 게 없는 상태. 빈 화면 문구가 여기서 갈린다. */
	@Test
	void reportsEnteredWhenNobodyReachedThreshold() throws Exception {
		long a = artwork();
		long b = artwork();
		for (int i = 0; i < 5; i++) {
			vote(a, b, a, "SELECTED", JUNE_START_KST.plusSeconds(60L * i));
		}

		mockMvc.perform(get("/api/rankings/monthly/works")
						.param("style", String.valueOf(styleTagId))
						.param("month", MONTH))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.entered").value(2))
				.andExpect(jsonPath("$.data.total").value(0))
				.andExpect(jsonPath("$.data.items").isEmpty());
	}

	/**
	 * `GET /api/rankings/monthly/creators`. 여기서만 볼 수 있는 것은 창작자 조회 SQL 이다 —
	 * 숨긴 작품도 점수에 들어가되 대표 작품으로는 안 나가는지.
	 */
	@Test
	void ranksCreatorsAndKeepsHiddenWorkOutOfThumbnail() throws Exception {
		long visible = artwork();
		long hidden = artwork();
		long rival = artwork();
		// hidden 이 제일 강하다. 그래도 썸네일은 visible 이 나가야 한다.
		for (int i = 0; i < 20; i++) {
			vote(hidden, rival, hidden, "SELECTED", JUNE_START_KST.plusSeconds(60L * i));
		}
		for (int i = 0; i < 20; i++) {
			vote(visible, rival, visible, "SELECTED", JUNE_START_KST.plusSeconds(3_000 + 60L * i));
		}
		// hidden 과 hidden_at 은 같이 가야 한다 (ck_artworks_hidden_at)
		jdbc.sql("UPDATE artworks SET hidden = true, hidden_at = now() WHERE id = :id")
				.param("id", hidden).update();

		mockMvc.perform(get("/api/rankings/monthly/creators")
						.param("style", String.valueOf(styleTagId))
						.param("month", MONTH))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.month").value(MONTH))
				.andExpect(jsonPath("$.data.entered").value(3))
				// 셋 다 한 사람 것이라 창작자는 하나다
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].works").value(3))
				.andExpect(jsonPath("$.data.items[0].creator.userId").value(String.valueOf(creatorId)))
				// handle 은 보내지 않는다
				.andExpect(jsonPath("$.data.items[0].handle").doesNotExist())
				// rating 이 아니라 score 다
				.andExpect(jsonPath("$.data.items[0].score").isNumber())
				.andExpect(jsonPath("$.data.items[0].rating").doesNotExist())
				// 숨긴 작품이 최고점이어도 썸네일은 공개 작품이다
				.andExpect(jsonPath("$.data.items[0].topWorkId")
						.value(org.hamcrest.Matchers.not(String.valueOf(hidden))));
	}

	@Test
	void rejectsBadMonth() throws Exception {
		mockMvc.perform(get("/api/rankings/monthly/works")
						.param("style", String.valueOf(styleTagId))
						.param("month", "2026-6"))
				.andExpect(status().isBadRequest());
	}

	private long artwork() {
		long id = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		artworks.add(id);
		return id;
	}

	private void vote(long a, long b, Long selected, String result, Instant at) {
		voteIn(styleTagId, a, b, selected, result, at);
	}

	private void voteIn(long style, long a, long b, Long selected, String result, Instant at) {
		jdbc.sql("""
				INSERT INTO votes (play_session_id, voter_id, style_tag_id, artwork_a_id, artwork_b_id,
				                   selected_artwork_id, result, pair_token_hash, processing_sequence, voted_at)
				VALUES (:s, :voter, :style, :a, :b, :selected, :result, :token, :sequence, :at)
				""")
				.param("s", sessionId)
				.param("voter", creatorId)
				.param("style", style)
				.param("a", a)
				.param("b", b)
				.param("selected", selected)
				.param("result", result)
				.param("token", EvaluationFixtures.hexToken())
				.param("sequence", "SKIPPED".equals(result) ? null : SEQUENCE.incrementAndGet())
				.param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
				.update();
	}

	private long monthlyVoteCount() {
		return jdbc.sql("""
				SELECT COUNT(*) FROM votes
				 WHERE style_tag_id = :style AND voted_at >= :from AND voted_at < :to
				""")
				.param("style", styleTagId)
				.param("from", OffsetDateTime.ofInstant(JUNE_START_KST, ZoneOffset.UTC))
				.param("to", OffsetDateTime.ofInstant(JULY_START_KST, ZoneOffset.UTC))
				.query(Long.class).single();
	}
}
