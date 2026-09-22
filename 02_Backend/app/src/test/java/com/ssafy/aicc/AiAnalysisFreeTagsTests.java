package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.client.AiAnalysisResponse;
import com.ssafy.aicc.artwork.client.AiAnalysisResult;
import com.ssafy.aicc.artwork.service.AiAnalysisJobClaimService;
import com.ssafy.aicc.artwork.service.AiAnalysisResultService;
import com.ssafy.aicc.artwork.service.ClaimedAiAnalysisJob;

import tools.jackson.databind.ObjectMapper;

/**
 * VLM 이 낸 <b>자유 태그</b>가 작품에 붙는지.
 *
 * <p>화풍·주제·분위기는 닫힌 사전에서 고르므로 {@code ai_analysis_job_tags} 에 담겼다가
 * 작품에 붙는다. <b>자유 태그는 사전에 없다.</b> 그 표의 {@code axis} 는 세 축뿐이라 담을
 * 자리가 없고, 그래서 따로 다루지 않으면 갈 곳이 없다.
 *
 * <p>실제로 그랬다 — {@code AiAnalysisResponse.freeTags} 를 읽어 형식까지 검사해 놓고
 * 아무 데도 저장하지 않았다. {@code hybrid} 엔진을 켜도 <b>VLM 이 낸 키워드가 화면에도
 * 검색에도 안 나왔다.</b> 2026-09-22 에 로컬에서 qwen2.5vl 을 띄워 보고 알았다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.ai.enabled=true",
		"aicc.ai.internal-key=test-internal-key",
		"aicc.ai.vocabulary.sync-enabled=false",
		// 스케줄러가 끼어들면 잡을 먼저 집어가 claimNext 가 빈손으로 온다.
		"aicc.ai.worker.initial-delay=600s"
})
// **롤백한다.** 안 붙이면 여기서 만든 작품이 남아 다른 시험의 집계를 바꾼다 —
// 실제로 ArtworkCatalogApiTests 의 workCount 가 1 에서 5 로 늘어 깨졌다.
@Transactional
class AiAnalysisFreeTagsTests {

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private AiAnalysisJobClaimService claims;

	@Autowired
	private AiAnalysisResultService results;

	@Autowired
	private ObjectMapper objectMapper;

	/**
	 * 읽기 전에 flush 하려고 받는다.
	 *
	 * <p>시험 전체가 한 트랜잭션이라 Hibernate 가 아직 안 내보낸 INSERT 를 raw SQL 이 못 본다.
	 * 마지막에 붙인 태그만 빠져 보였다 — 앞의 것들은 Tag 를 찾는 JPQL 앞에서 자동 flush 가
	 * 돌아 우연히 나갔을 뿐이다. 우연에 기대면 순서를 바꿀 때마다 깨진다.
	 */
	@Autowired
	private jakarta.persistence.EntityManager entityManager;

	@Test
	void attachesTheVlmKeywordsAsHashtags() {
		long artworkId = pendingArtwork();
		ClaimedAiAnalysisJob claim = claim(artworkId);

		results.succeed(claim, analysis(List.of("도시 거리", "자연광", "버스")), false);

		// 공백은 지우고 소문자로 — 사람이 단 해시태그와 같은 규칙이라야 같은 태그로 모인다.
		assertThat(hashtagCodes(artworkId)).containsExactlyInAnyOrder("도시거리", "자연광", "버스");
		// 확신도는 비운다. VLM 은 확신을 계산해서 내지 않는다.
		assertThat(hashtagConfidences(artworkId)).containsOnlyNulls();
	}

	/** 다시 분석하면 <b>예전 AI 태그는 지우고</b> 사람이 단 것은 남긴다. */
	@Test
	void replacesItsOwnHashtagsButKeepsTheUserOnes() {
		long artworkId = pendingArtwork();
		long mine = hashtag("내가단것");
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, source) VALUES (:a, :t, 'USER')")
				.param("a", artworkId).param("t", mine).update();

		results.succeed(claim(artworkId), analysis(List.of("첫번째")), false);
		assertThat(hashtagCodes(artworkId)).containsExactlyInAnyOrder("내가단것", "첫번째");

		// 두 번째 분석 — 첫 번째가 남아 쌓이면 안 된다.
		requeue(artworkId);
		results.succeed(claim(artworkId), analysis(List.of("두번째")), false);
		assertThat(hashtagCodes(artworkId)).containsExactlyInAnyOrder("내가단것", "두번째");
	}

	/** 형식에 안 맞는 것은 건너뛴다. 낱말 하나로 분석 전체를 실패시키지 않는다. */
	@Test
	void skipsMalformedKeywordsInsteadOfFailing() {
		long artworkId = pendingArtwork();

		results.succeed(claim(artworkId), analysis(List.of("멀쩡한것", "쉼표,있음", "점.있음", "   ")), false);

		assertThat(hashtagCodes(artworkId)).containsExactly("멀쩡한것");
	}

	/** 자유 태그가 없어도 터지지 않는다. `clip` 엔진은 늘 빈 목록을 준다. */
	@Test
	void doesNothingWhenThereAreNoFreeTags() {
		long artworkId = pendingArtwork();

		results.succeed(claim(artworkId), analysis(List.of()), false);

		assertThat(hashtagCodes(artworkId)).isEmpty();
	}

	// ── 거들기 ────────────────────────────────────────────────

	private long pendingArtwork() {
		long userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "자유태그-" + System.nanoTime() % 1_000_000)
				.query(Long.class).single();
		// ck_artworks_upload_state 가 요구한다 — 업로드가 끝난 상태면 치수·해시까지
		// 전부 차 있어야 한다. 하나라도 비우면 INSERT 가 거절된다.
		long artworkId = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, origin, status, image_object_key, image_original_filename,
				    image_content_type, image_size_bytes, image_width, image_height,
				    image_sha256_hash, upload_expires_at, upload_completed_at
				)
				VALUES (:u, '자유태그 시험', 'UPLOADED', 'ANALYSIS_PENDING', :k, 'x.png',
				        'image/png', 1024, 1024, 1024, :h,
				        CURRENT_TIMESTAMP + INTERVAL '15 minutes', CURRENT_TIMESTAMP)
				RETURNING id""")
				.param("u", userId).param("k", "works/" + userId + "/x.png")
				// uk_artworks_creator_image_hash 가 있다. 작품마다 달라야 한다.
				.param("h", String.format("%064x", userId))
				.query(Long.class).single();
		queueJob(artworkId, 1);
		return artworkId;
	}

	private void queueJob(long artworkId, int revision) {
		jdbc.sql("""
				INSERT INTO ai_analysis_jobs (artwork_id, revision, request_id, status)
				VALUES (:a, :r, gen_random_uuid(), 'QUEUED')""")
				.param("a", artworkId).param("r", revision).update();
	}

	/** 같은 작품을 한 번 더 분석시킨다. 개정판을 올려야 유니크 제약에 안 걸린다. */
	private void requeue(long artworkId) {
		jdbc.sql("UPDATE artworks SET status = 'ANALYSIS_PENDING' WHERE id = :a")
				.param("a", artworkId).update();
		int next = jdbc.sql("SELECT max(revision) + 1 FROM ai_analysis_jobs WHERE artwork_id = :a")
				.param("a", artworkId).query(Integer.class).single();
		queueJob(artworkId, next);
	}

	private ClaimedAiAnalysisJob claim(long artworkId) {
		ClaimedAiAnalysisJob claimed = claims.claimNext(OffsetDateTime.now(), Duration.ofMinutes(2))
				.orElseThrow(() -> new IllegalStateException("집을 잡이 없다"));
		if (claimed.artworkId() != artworkId) {
			throw new IllegalStateException("다른 작품의 잡을 집었다: " + claimed.artworkId());
		}
		return claimed;
	}

	private long hashtag(String code) {
		return jdbc.sql("INSERT INTO tags (category, code, display_name) "
						+ "VALUES ('HASHTAG', :c, :c) RETURNING id")
				.param("c", code).query(Long.class).single();
	}

	private List<String> hashtagCodes(long artworkId) {
		entityManager.flush();
		return jdbc.sql("""
				SELECT t.code FROM artwork_tags at JOIN tags t ON t.id = at.tag_id
				 WHERE at.artwork_id = :a AND t.category = 'HASHTAG' ORDER BY t.code""")
				.param("a", artworkId).query(String.class).list();
	}

	private List<BigDecimal> hashtagConfidences(long artworkId) {
		entityManager.flush();
		return jdbc.sql("""
				SELECT at.confidence FROM artwork_tags at JOIN tags t ON t.id = at.tag_id
				 WHERE at.artwork_id = :a AND t.category = 'HASHTAG' AND at.source = 'AI'""")
				.param("a", artworkId).query(BigDecimal.class).list();
	}

	/**
	 * 화풍 하나에 자유 태그만 달린 응답.
	 *
	 * <p>주제·분위기를 비우는 이유는 <b>시험 DB 에 그 축의 태그가 없기</b> 때문이다 —
	 * 마이그레이션은 화풍만 심고 나머지는 어휘 동기화가 ML 에서 받아 채운다.
	 */
	private AiAnalysisResult analysis(List<String> freeTags) {
		AiAnalysisResponse response = new AiAnalysisResponse(
				"0.2", "a",
				new AiAnalysisResponse.Tags(
						List.of(new AiAnalysisResponse.TagResult("style-1", new BigDecimal("0.91"), null)),
						List.of(), List.of()),
				new AiAnalysisResponse.ComponentResult("ok", null),
				new AiAnalysisResponse.ModerationResult("ok", "allow", Map.of(), List.of()),
				new AiAnalysisResponse.Model("clip + qwen2.5vl:7b", "qwen2.5vl:7b"),
				freeTags, null, List.of(), 1300, Map.of(), false);
		return new AiAnalysisResult(response, objectMapper.valueToTree(response));
	}
}
