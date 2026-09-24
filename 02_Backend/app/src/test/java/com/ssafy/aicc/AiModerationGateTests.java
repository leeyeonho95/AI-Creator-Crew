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
 * 심사기가 <b>없을 때</b> 작품을 어떻게 받을 것인가.
 *
 * <p>EC2 의 ml 은 {@code TAG_ENGINE=clip} 이라 유해성 심사기가 없다. 그때 ML 은
 * {@code status=failed} 와 함께 {@code decision=review} 를 보낸다 —
 * {@code "error": "no moderator in this engine (use engine=hybrid)"}.
 *
 * <p><b>그 {@code review} 는 「의심스럽다」가 아니라 「판정할 수가 없었다」는 뜻이다.</b>
 * 전에는 둘을 구분하지 않아 <b>올라오는 작품이 전부 검수 대기에 쌓였다.</b>
 * 2026-09-24 운영에서 실제로 그랬다 — 작품 616 이 {@code REVIEW_NEEDED} 로 앉고
 * 태그가 하나도 안 붙어, 등록 화면이 그림도 모델도 못 찾았다
 * ({@code GET /api/works/616} 이 404).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.ai.enabled=true",
		"aicc.ai.internal-key=test-internal-key",
		"aicc.ai.vocabulary.sync-enabled=false",
		"aicc.ai.worker.initial-delay=600s"
})
@Transactional
class AiModerationGateTests {

	@Autowired private JdbcClient jdbc;
	@Autowired private AiAnalysisJobClaimService claims;
	@Autowired private AiAnalysisResultService results;
	@Autowired private ObjectMapper objectMapper;
	@Autowired private jakarta.persistence.EntityManager entityManager;

	/**
	 * <b>심사기가 없으면 통과시킨다.</b> 이 시험이 이 변경의 핵심이다.
	 *
	 * <p>태그까지 붙어야 한다 — {@code REVIEW_NEEDED} 로 앉으면 축 태그가
	 * {@code ai_analysis_job_tags} 에만 담기고 작품에는 안 붙는다. 그러면 대표 화풍이
	 * 없어 작품 상세가 404 가 된다.
	 */
	@Test
	void letsTheWorkThroughWhenThereIsNoModerator() {
		long artworkId = pendingArtwork();

		results.succeed(claim(artworkId), unjudged(), false, false);

		entityManager.flush();
		assertThat(status(artworkId)).isEqualTo("ACTIVE");
		assertThat(styleTagCount(artworkId)).isEqualTo(1);
	}

	/** 기본값은 <b>사람이 본다.</b> 심사기를 붙인 환경의 안전장치를 그대로 둔다. */
	@Test
	void stillAsksForReviewWhenModerationIsRequired() {
		long artworkId = pendingArtwork();

		results.succeed(claim(artworkId), unjudged(), false, true);

		entityManager.flush();
		assertThat(status(artworkId)).isEqualTo("REVIEW_NEEDED");
	}

	/**
	 * <b>게이트를 통째로 여는 것이 아니다.</b> 심사기가 실제로 판정한 결과는 그대로 따른다 —
	 * 끄는 것은 「못 했다」의 해석일 뿐이다.
	 */
	@Test
	void stillBlocksWhatTheModeratorActuallyRejected() {
		long artworkId = pendingArtwork();

		results.succeed(claim(artworkId), judged("block"), false, false);

		entityManager.flush();
		assertThat(status(artworkId)).isEqualTo("REJECTED");
	}

	/** 판정이 「사람이 봐야 한다」면 심사기가 없다고 해서 통과시키지 않는다. */
	@Test
	void stillAsksForReviewWhenTheModeratorSaidSo() {
		long artworkId = pendingArtwork();

		results.succeed(claim(artworkId), judged("review"), false, false);

		entityManager.flush();
		assertThat(status(artworkId)).isEqualTo("REVIEW_NEEDED");
	}

	// ── 거들기 ────────────────────────────────────────────────

	/** 심사기가 없을 때 ML 이 실제로 보내는 모양(2026-09-24 운영 응답 그대로). */
	private AiAnalysisResult unjudged() {
		return response(new AiAnalysisResponse.ModerationResult("failed", "review", Map.of(), List.of()),
				new AiAnalysisResponse.Model("openai/clip-vit-large-patch14", "none"));
	}

	private AiAnalysisResult judged(String decision) {
		return response(new AiAnalysisResponse.ModerationResult("ok", decision, Map.of(), List.of()),
				new AiAnalysisResponse.Model("clip + qwen2.5vl:7b", "qwen2.5vl:7b"));
	}

	private AiAnalysisResult response(
			AiAnalysisResponse.ModerationResult moderation, AiAnalysisResponse.Model model) {
		AiAnalysisResponse response = new AiAnalysisResponse(
				"0.2", "a",
				new AiAnalysisResponse.Tags(
						List.of(new AiAnalysisResponse.TagResult("style-1", new BigDecimal("0.48"), null)),
						List.of(), List.of()),
				new AiAnalysisResponse.ComponentResult("ok", null),
				moderation, model,
				List.of(), null, List.of(), 3239, Map.of(), false);
		return new AiAnalysisResult(response, objectMapper.valueToTree(response));
	}

	private String status(long artworkId) {
		return jdbc.sql("SELECT status FROM artworks WHERE id = :id")
				.param("id", artworkId).query(String.class).single();
	}

	/** 작품에 **실제로 붙은** 대표 화풍. job_tags 에만 담긴 것은 세지 않는다. */
	private int styleTagCount(long artworkId) {
		return jdbc.sql("""
				SELECT count(*) FROM artwork_tags link
				  JOIN tags t ON t.id = link.tag_id
				 WHERE link.artwork_id = :id AND t.category = 'STYLE' AND link.primary_style""")
				.param("id", artworkId).query(Integer.class).single();
	}

	private long pendingArtwork() {
		long userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "심사-" + System.nanoTime() % 1_000_000)
				.query(Long.class).single();
		long artworkId = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, origin, status, image_object_key, image_original_filename,
				    image_content_type, image_size_bytes, image_width, image_height,
				    image_sha256_hash, upload_expires_at, upload_completed_at
				)
				VALUES (:u, '심사 시험', 'GENERATED', 'ANALYSIS_PENDING', :k, 'x.png',
				        'image/png', 1024, 1024, 1024, :h,
				        CURRENT_TIMESTAMP + INTERVAL '15 minutes', CURRENT_TIMESTAMP)
				RETURNING id""")
				.param("u", userId).param("k", "works/" + userId + "/m.png")
				.param("h", String.format("%064x", userId))
				.query(Long.class).single();
		jdbc.sql("""
				INSERT INTO ai_analysis_jobs (artwork_id, revision, request_id, status)
				VALUES (:a, 1, gen_random_uuid(), 'QUEUED')""")
				.param("a", artworkId).update();
		return artworkId;
	}

	private ClaimedAiAnalysisJob claim(long artworkId) {
		ClaimedAiAnalysisJob claimed = claims.claimNext(OffsetDateTime.now(), Duration.ofMinutes(2))
				.orElseThrow(() -> new IllegalStateException("집을 잡이 없다"));
		// 다른 시험이 남긴 잡을 집으면 단언이 엉뚱한 작품을 본다. 여기서 막는다.
		if (claimed.artworkId() != artworkId) {
			throw new IllegalStateException("다른 작품의 잡을 집었다: " + claimed.artworkId());
		}
		return claimed;
	}
}
