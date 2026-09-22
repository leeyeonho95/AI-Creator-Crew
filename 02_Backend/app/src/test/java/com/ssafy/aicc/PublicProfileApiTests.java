package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;

/**
 * `GET /api/users/{id}` — 남에게 보이는 프로필(SC-25).
 *
 * <p>화면 스키마(`PublicProfileSchema`)에 `.optional()` 이 하나도 없다. 칸 하나만 빠져도 zod 가
 * 응답 전체를 버린다. 그래서 값보다 먼저 <b>칸이 다 있는지</b>를 단정한다.
 *
 * <p><b>로그인 없이 열려야 한다.</b> 발주자나 채용 담당이 링크로 받아 보는 자리다. 동시에
 * {@code /api/users/me} 는 계속 막혀 있어야 한다 — 보안 설정의 순서가 뒤집히면 내 정보가
 * 통째로 새어 나간다. 마지막 두 시험이 그 경계를 지킨다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class PublicProfileApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private ArtworkImageUrlResolver imageUrlResolver;

	private long userId;
	private long styleTagId;

	@BeforeEach
	void seed() {
		userId = insertUser();
		styleTagId = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1")
				.query(Long.class).single();
		when(imageUrlResolver.resolve(anyString()))
				.thenAnswer(call -> "https://signed.example/" + call.getArgument(0));
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id IN"
				+ " (SELECT id FROM artworks WHERE creator_id = :id)").param("id", userId).update();
		jdbc.sql("DELETE FROM artwork_tags WHERE artwork_id IN"
				+ " (SELECT id FROM artworks WHERE creator_id = :id)").param("id", userId).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	/** 막 가입한 사람. 빈 값이어도 칸은 전부 있어야 한다. */
	@Test
	void fillsEverySlotEvenForAnEmptyAccount() throws Exception {
		mockMvc.perform(get("/api/users/" + userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.handle").isString())
				.andExpect(jsonPath("$.data.nickname").isString())
				.andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.hasKey("profileImage")))
				.andExpect(jsonPath("$.data.headline").isString())
				.andExpect(jsonPath("$.data.standings").isArray())
				.andExpect(jsonPath("$.data.bestWorks").isArray())
				.andExpect(jsonPath("$.data.activity.matches").value(0))
				.andExpect(jsonPath("$.data.activity.works").value(0))
				.andExpect(jsonPath("$.data.activity.joinedAt").isString())
				.andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.hasKey("mentor")))
				.andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.hasKey("verify")));
	}

	/** 순위가 없으면 「0위」가 아니라 <b>무엇이 없는지</b>를 말한다. */
	@Test
	void saysWhatIsMissingWhenThereIsNoStandingYet() throws Exception {
		insertArtwork(false);

		mockMvc.perform(get("/api/users/" + userId))
				.andExpect(jsonPath("$.data.headline")
						.value("아직 순위에 오르지 않았습니다 · 1작 출품"));
	}

	/**
	 * 모수가 작으면 백분율을 안 쓴다. <b>「상위 100%」는 자랑이 아니다.</b>
	 * 창작자가 혼자뿐이면 티어로 적는다.
	 */
	@Test
	void writesTierInsteadOfPercentWhenThePoolIsTiny() throws Exception {
		rated(1500, 20);
		rated(1400, 20);
		rated(1300, 20);

		mockMvc.perform(get("/api/users/" + userId))
				// 평균 1400 → PLATINUM, 경기 60
				.andExpect(jsonPath("$.data.headline")
						.value(org.hamcrest.Matchers.containsString("60경기 블라인드 평가 기준")))
				.andExpect(jsonPath("$.data.headline")
						.value(org.hamcrest.Matchers.endsWith("플래티넘")))
				.andExpect(jsonPath("$.data.standings[0].score").value(1400))
				.andExpect(jsonPath("$.data.activity.matches").value(60));
	}

	/** 대표작은 레이팅 순이고 <b>숨긴 작품은 안 나간다</b> — 썸네일 주소가 그대로 새어 나간다. */
	@Test
	void showsTopRatedPublicWorksOnly() throws Exception {
		long low = insertRated(insertArtwork(false), 1100, 20);
		long high = insertRated(insertArtwork(false), 1900, 20);
		insertRated(insertArtwork(true), 2000, 20);

		mockMvc.perform(get("/api/users/" + userId))
				.andExpect(jsonPath("$.data.bestWorks.length()").value(2))
				.andExpect(jsonPath("$.data.bestWorks[0].workId").value(String.valueOf(high)))
				.andExpect(jsonPath("$.data.bestWorks[0].rating").value(1900))
				.andExpect(jsonPath("$.data.bestWorks[1].workId").value(String.valueOf(low)))
				.andExpect(jsonPath("$.data.bestWorks[0].thumbUrl",
						org.hamcrest.Matchers.startsWith("https://signed.example/")));
	}

	/**
	 * 공개를 꺼두면 <b>404</b>다.
	 *
	 * <p>403 을 주면 「이 사람은 있는데 숨겼다」가 새어 나가서, 번호를 하나씩 넣어보는 것만으로
	 * 누가 가입했는지 알 수 있다.
	 */
	@Test
	void answersNotFoundWhenTheOwnerTurnedItOff() throws Exception {
		jdbc.sql("UPDATE users SET public_profile = false WHERE id = :id").param("id", userId).update();

		mockMvc.perform(get("/api/users/" + userId))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
	}

	@Test
	void answersNotFoundForSomeoneWhoDoesNotExist() throws Exception {
		mockMvc.perform(get("/api/users/" + (userId + 9_000_000)))
				.andExpect(status().isNotFound());
	}

	/** 링크로 받아 보는 자리다. 로그인 벽을 세우면 포트폴리오가 아니다. */
	@Test
	void opensWithoutLogin() throws Exception {
		mockMvc.perform(get("/api/users/" + userId)).andExpect(status().isOk());
	}

	/**
	 * <b>경계 시험.</b> 공개 규칙(`/api/users/*`)이 `/api/users/me` 를 삼키면 안 된다.
	 * 보안 설정에서 순서가 뒤집히면 내 정보·설정·지갑·내 작품이 통째로 열린다.
	 */
	@Test
	void keepsMyOwnEndpointsBehindLogin() throws Exception {
		mockMvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/users/me/profile")).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/users/me/settings")).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/users/me/wallet")).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/users/me/works")).andExpect(status().isUnauthorized());
	}

	private long insertUser() {
		return jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "pub-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
	}

	private void rated(int ratingPoints, int matchCount) {
		insertRated(insertArtwork(false), ratingPoints, matchCount);
	}

	private long insertRated(long artworkId, int ratingPoints, int matchCount) {
		jdbc.sql("INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses, comparison_count,"
						+ " algorithm_version) VALUES (:a, :r, :w, 0, :c, 'elo-int-v1')")
				.param("a", artworkId).param("r", ratingPoints * 1000L)
				.param("w", matchCount).param("c", matchCount)
				.update();
		return artworkId;
	}

	private long insertArtwork(boolean hidden) {
		String objectKey = "works/public-profile-test/" + UUID.randomUUID() + ".png";
		long artworkId = jdbc.sql("INSERT INTO artworks (creator_id, title, status, origin, hidden, hidden_at,"
						+ " image_object_key, image_content_type, image_size_bytes, image_width, image_height,"
						+ " image_sha256_hash, upload_expires_at, upload_completed_at) VALUES (:creatorId,"
						+ " '공개 프로필 점검', 'ACTIVE', 'UPLOADED', :hidden,"
						+ " CASE WHEN :hidden THEN CURRENT_TIMESTAMP ELSE NULL END, :objectKey, 'image/png',"
						+ " 1000, 1024, 1024, :hash, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id")
				.param("creatorId", userId)
				.param("hidden", hidden)
				.param("objectKey", objectKey)
				.param("hash", String.format("%064x", objectKey.hashCode() & 0xffffffffL))
				.query(Long.class).single();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)"
						+ " VALUES (:a, :t, true, 'USER')")
				.param("a", artworkId).param("t", styleTagId).update();
		return artworkId;
	}
}
