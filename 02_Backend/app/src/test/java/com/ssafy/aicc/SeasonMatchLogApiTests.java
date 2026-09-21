package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
 * `GET /api/seasons/matches` (`-223` ②).
 *
 * <p>이 응답이 체인에 봉인될 머클루트의 원본이다. 검증 CLI 가 헤더를 한 글자씩 대조하고 리프를
 * 그대로 해싱하므로, <b>형식이 어긋나면 봉인된 시즌이 영구히 불일치</b>가 된다.
 *
 * <ul>
 *   <li>헤더가 `match_id,work_a,work_b,choice,voted_at` 인가
 *   <li>`SKIPPED` 가 빠지는가 — 넣으면 봉인된 matchCount 가 실제와 달라진다
 *   <li>`voted_at` 이 epoch 초 정수인가 — 리프가 uint64 로 해싱한다
 *   <li>`match_id` 오름차순인가 — 머클 리프 순서다
 *   <li>로그인 없이 열리는가 — 못 믿는 외부인이 확인하는 자리다
 * </ul>
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class SeasonMatchLogApiTests {

	private static final String MONTH = "2026-06";
	private static final Instant JUNE_START_KST = Instant.parse("2026-05-31T15:00:00Z");
	private static final Instant JULY_START_KST = Instant.parse("2026-06-30T15:00:00Z");

	private static final AtomicLong SEQUENCE = new AtomicLong(700_000L);

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long creatorId;
	private long styleTagId;
	private long sessionId;
	private final List<Long> artworks = new ArrayList<>();

	@BeforeEach
	void seed() {
		creatorId = EvaluationFixtures.insertUser(jdbc, "sm-" + SEQUENCE.incrementAndGet());
		// style-7 은 V10 에서 비활성화됐다. 활성 스타일이어야 STYLE_NOT_FOUND 가 안 난다.
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-9");
		sessionId = EvaluationFixtures.insertPlaySession(jdbc, creatorId, styleTagId);
		assertThat(monthlyVoteCount()).isZero();
	}

	/** 외래키 순서대로 지운다. 남기면 다른 테스트가 사용자를 못 지운다. */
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
	void servesCsvInTheExactFormatTheVerifierExpects() throws Exception {
		long a = artwork();
		long b = artwork();
		vote(a, b, a, "SELECTED", JUNE_START_KST.plusSeconds(60));
		vote(a, b, b, "SELECTED", JUNE_START_KST.plusSeconds(120));

		String body = csv();
		List<String> lines = body.lines().toList();

		assertThat(lines.get(0)).isEqualTo("match_id,work_a,work_b,choice,voted_at");
		assertThat(lines).hasSize(3);

		// choice 0 = work_a 승, 1 = work_b 승. 정규화는 체인 쪽에서 하므로 여기서는 원본 그대로다.
		assertThat(lines.get(1)).endsWith(",%d,%d,0,%d".formatted(a, b, JUNE_START_KST.plusSeconds(60).getEpochSecond()));
		assertThat(lines.get(2)).endsWith(",%d,%d,1,%d".formatted(a, b, JUNE_START_KST.plusSeconds(120).getEpochSecond()));

		// 모든 칸이 10진 정수여야 한다 — 파서가 소수·음수·빈 칸을 거부한다
		for (String line : lines.subList(1, lines.size())) {
			assertThat(line).matches("\\d+,\\d+,\\d+,[01],\\d+");
		}
	}

	@Test
	void leavesSkippedVotesOut() throws Exception {
		long a = artwork();
		long b = artwork();
		vote(a, b, a, "SELECTED", JUNE_START_KST.plusSeconds(60));
		vote(a, b, null, "SKIPPED", JUNE_START_KST.plusSeconds(120));

		assertThat(csv().lines().count())
				.as("헤더 1 + 경기 1. SKIPPED 가 들어가면 3이 된다")
				.isEqualTo(2);
	}

	@Test
	void ordersByMatchIdNotVotedAt() throws Exception {
		long a = artwork();
		long b = artwork();
		// 시간 역순으로 넣는다 — id 는 증가하지만 voted_at 은 감소한다
		vote(a, b, a, "SELECTED", JUNE_START_KST.plusSeconds(300));
		vote(a, b, a, "SELECTED", JUNE_START_KST.plusSeconds(200));
		vote(a, b, a, "SELECTED", JUNE_START_KST.plusSeconds(100));

		List<Long> ids = csv().lines().skip(1)
				.map(l -> Long.parseLong(l.split(",")[0]))
				.toList();

		assertThat(ids).isSorted();
	}

	@Test
	void cutsAtKstMonthBoundary() throws Exception {
		long a = artwork();
		long b = artwork();
		vote(a, b, a, "SELECTED", JUNE_START_KST);
		vote(a, b, a, "SELECTED", JUNE_START_KST.minusSeconds(1));
		vote(a, b, a, "SELECTED", JULY_START_KST);

		assertThat(csv().lines().count())
				.as("6월 시작 정각만 들어온다. 1초 전과 7월 정각은 빠진다")
				.isEqualTo(2);
	}

	@Test
	void servesEmptyCsvWithHeaderWhenNoMatches() throws Exception {
		String body = csv();

		assertThat(body).isEqualTo("match_id,work_a,work_b,choice,voted_at\n");
	}

	/** 파일로 받아 봉인 스크립트에 그대로 넘긴다. 이름이 예측 가능해야 한다. */
	@Test
	void sendsItAsADownloadableFile() throws Exception {
		mockMvc.perform(get("/api/seasons/matches")
						.param("style", String.valueOf(styleTagId))
						.param("month", MONTH))
				.andExpect(status().isOk())
				.andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
				.andExpect(header().string("Content-Disposition",
						org.hamcrest.Matchers.containsString("season-style%d-%s.csv".formatted(styleTagId, MONTH))));
	}

	@Test
	void rejectsBadMonth() throws Exception {
		mockMvc.perform(get("/api/seasons/matches")
						.param("style", String.valueOf(styleTagId))
						.param("month", "2026-6"))
				.andExpect(status().isBadRequest());
	}

	private String csv() throws Exception {
		return mockMvc.perform(get("/api/seasons/matches")
						.param("style", String.valueOf(styleTagId))
						.param("month", MONTH))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
	}

	private long artwork() {
		long id = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		artworks.add(id);
		return id;
	}

	private void vote(long a, long b, Long selected, String result, Instant at) {
		jdbc.sql("""
				INSERT INTO votes (play_session_id, voter_id, style_tag_id, artwork_a_id, artwork_b_id,
				                   selected_artwork_id, result, pair_token_hash, processing_sequence, voted_at)
				VALUES (:s, :voter, :style, :a, :b, :selected, :result, :token, :sequence, :at)
				""")
				.param("s", sessionId)
				.param("voter", creatorId)
				.param("style", styleTagId)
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
