package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;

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

import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * `GET /api/rankings/me`(api.md 3.4, RTG-08). 내 최고 자격 작품의 순위와, 아직 20회를 못 채운
 * 작품들의 남은 경기 수를 확인한다.
 *
 * <p>인증이 필요한 endpoint인데 Security의 GET 공개 목록에 `/api/rankings/**`가 있어 함께 열려 있었다.
 * 그 구멍을 막았는지도 여기서 본다 — 비로그인 호출이 401이어야 하고 500이면 안 된다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class MyRankingApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long styleTagId;
	private long me;
	private final List<Long> users = new ArrayList<>();

	@BeforeEach
	void seed() {
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-6");
		me = user("mr-me");
		assertThat(eligibleCount()).isZero();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("""
				DELETE FROM artwork_ratings WHERE artwork_id IN (
					SELECT id FROM artworks WHERE creator_id IN (:ids)
				)
				""").param("ids", users).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id IN (:ids)").param("ids", users).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:ids)").param("ids", users).update();
		users.clear();
	}

	@Test
	void reportsMyBestWorkWithItsRankAmongEveryEligibleWork() throws Exception {
		long rival = user("mr-rival");
		eligible(rival, 1_900_000L);
		eligible(rival, 1_700_000L);
		long myBest = eligible(me, 1_500_000L);
		eligible(me, 1_200_000L);

		mockMvc.perform(get("/api/rankings/me")
					.with(authentication(actor(me)))
					.param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.best.workId").value(String.valueOf(myBest)))
				.andExpect(jsonPath("$.data.best.rating").value(1500))
				// 1900, 1700 다음이므로 3위. total은 자격 작품 4개다.
				.andExpect(jsonPath("$.data.best.rank").value(3))
				.andExpect(jsonPath("$.data.best.total").value(4))
				.andExpect(jsonPath("$.data.best.thumbUrl", startsWith("http")))
				// Snapshot 기능(커밋 8)이 없어 변화량은 아직 null이다. doesNotExist()는 필드가 사라져도
				// 통과하므로, null이 계약인 이 필드는 값으로 단언한다.
				.andExpect(jsonPath("$.data.best.delta").value(nullValue()))
				.andExpect(jsonPath("$.data.pending.works").value(0))
				.andExpect(jsonPath("$.data.pending.matchesNeeded").value(0));
	}

	/** 자격 작품이 없으면 `best`가 없다. `pending`은 그래도 채워진다. */
	@Test
	void leavesBestEmptyWhenNoWorkIsEligibleYet() throws Exception {
		// 한 판 모자란 것 + 아예 안 붙은 것 → 남은 경기 1 + 임계값
		artworkWith(me, 1_800_000L, RatingDisclosure.RANK_ELIGIBLE_FROM - 1, 0);
		EvaluationFixtures.insertActiveArtwork(jdbc, me, styleTagId);

		mockMvc.perform(get("/api/rankings/me")
					.with(authentication(actor(me)))
					.param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.best").value(nullValue()))
				.andExpect(jsonPath("$.data.pending.works").value(2))
				.andExpect(jsonPath("$.data.pending.matchesNeeded").value(1 + RatingDisclosure.RANK_ELIGIBLE_FROM));
	}

	/** 자격을 채운 작품은 `pending`에서 빠진다. 두 값이 같은 작품을 두 번 세지 않는다. */
	@Test
	void countsOnlyWorksStillShortOfTwentyMatches() throws Exception {
		eligible(me, 1_400_000L);
		artworkWith(me, 1_100_000L, RatingDisclosure.RANK_ELIGIBLE_FROM - 1, 0);

		mockMvc.perform(get("/api/rankings/me")
					.with(authentication(actor(me)))
					.param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.best.rank").value(1))
				.andExpect(jsonPath("$.data.best.total").value(1))
				.andExpect(jsonPath("$.data.pending.works").value(1))
				.andExpect(jsonPath("$.data.pending.matchesNeeded").value(1));
	}

	/** 숨긴 작품은 랭킹에 오르지 못하므로 `best`도 `pending`도 아니다. */
	@Test
	void ignoresHiddenWorksOnBothSides() throws Exception {
		long visible = eligible(me, 1_200_000L);
		long hiddenEligible = EvaluationFixtures.insertArtwork(jdbc, me, styleTagId, "ACTIVE", true);
		EvaluationFixtures.insertRating(jdbc, hiddenEligible, 1_900_000L, 40, 0);
		long hiddenPending = EvaluationFixtures.insertArtwork(jdbc, me, styleTagId, "ACTIVE", true);
		EvaluationFixtures.insertRating(jdbc, hiddenPending, 1_000_000L, 5, 0);

		mockMvc.perform(get("/api/rankings/me")
					.with(authentication(actor(me)))
					.param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.best.workId").value(String.valueOf(visible)))
				.andExpect(jsonPath("$.data.pending.works").value(0));
	}

	/** 다른 스타일의 내 작품은 섞이지 않는다. */
	@Test
	void keepsStylesSeparate() throws Exception {
		// V10 이후 style-7 은 비활성이다. 활성 스타일이어야 랭킹 API 가 404 를 내지 않는다.
		long otherStyle = EvaluationFixtures.styleTagId(jdbc, "style-2");
		long otherWork = EvaluationFixtures.insertActiveArtwork(jdbc, me, otherStyle);
		EvaluationFixtures.insertRating(jdbc, otherWork, 1_900_000L, 40, 0);

		mockMvc.perform(get("/api/rankings/me")
					.with(authentication(actor(me)))
					.param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.best").value(nullValue()))
				.andExpect(jsonPath("$.data.pending.works").value(0));
	}

	@Test
	void reportsNothingForAStyleWhereIHaveNoWork() throws Exception {
		long rival = user("mr-other");
		eligible(rival, 1_500_000L);

		mockMvc.perform(get("/api/rankings/me")
					.with(authentication(actor(me)))
					.param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.best").value(nullValue()))
				.andExpect(jsonPath("$.data.pending.works").value(0))
				.andExpect(jsonPath("$.data.pending.matchesNeeded").value(0));
	}

	/**
	 * Security의 GET 공개 목록에 `/api/rankings/**`가 있어 `/me`도 열려 있었다. 인증 주체가 null이 되어
	 * 500이 나가던 경로다. 401이어야 한다.
	 */
	@Test
	void requiresAuthenticationInsteadOfLeakingAServerError() throws Exception {
		mockMvc.perform(get("/api/rankings/me").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	/** 목록 두 개는 그대로 공개다. /me 규칙을 앞에 넣어도 이쪽이 막히면 안 된다. */
	@Test
	void keepsTheListEndpointsPublic() throws Exception {
		mockMvc.perform(get("/api/rankings/works").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk());
		mockMvc.perform(get("/api/rankings/creators").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk());
	}

	@Test
	void rejectsAStyleThatDoesNotExist() throws Exception {
		long missing = jdbc.sql("SELECT MAX(id) + 1000 FROM tags").query(Long.class).single();

		mockMvc.perform(get("/api/rankings/me")
					.with(authentication(actor(me)))
					.param("style", String.valueOf(missing)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("STYLE_NOT_FOUND"));
	}

	@Test
	void requiresTheStyleParameter() throws Exception {
		mockMvc.perform(get("/api/rankings/me").with(authentication(actor(me))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	private long user(String nickname) {
		long id = EvaluationFixtures.insertUser(jdbc, nickname);
		users.add(id);
		return id;
	}

	private long eligible(long creatorId, long ratingMilli) {
		return artworkWith(creatorId, ratingMilli, 20, 0);
	}

	private long artworkWith(long creatorId, long ratingMilli, long wins, long losses) {
		long artworkId = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		EvaluationFixtures.insertRating(jdbc, artworkId, ratingMilli, wins, losses);
		return artworkId;
	}

	private static UsernamePasswordAuthenticationToken actor(long userId) {
		AuthenticatedPrincipal principal = () -> userId;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}

	private long eligibleCount() {
		return jdbc.sql("""
				SELECT COUNT(*) FROM artwork_ratings r
				JOIN artworks a ON a.id = r.artwork_id AND a.status = 'ACTIVE' AND a.hidden = false
				JOIN artwork_tags t ON t.artwork_id = a.id AND t.primary_style = true AND t.tag_id = :style
				WHERE r.comparison_count >= :minMatches
				""")
				.param("style", styleTagId)
				.param("minMatches", RatingDisclosure.RANK_ELIGIBLE_FROM)
				.query(Long.class).single();
	}
}
