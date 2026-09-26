package com.ssafy.aicc;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 작품 검수(SC-30).
 *
 * <p>가장 중요한 것은 <b>승인이 AI 태그를 같이 옮기는가</b>다. 상태만 ACTIVE 로 바꾸면
 * 작품은 보이지만 온체인 등록이 영영 안 된다 — `WorkRegistrationRequestTransaction`(Artwork 소유) 이
 * 대표 화풍 Tag 의 source 가 AI 인 것만 후보로 잡기 때문이다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdminArtworkReviewApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbcClient;

	@Autowired
	private jakarta.persistence.EntityManager entityManager;

	@Autowired
	private com.ssafy.aicc.artwork.registration.WorkRegistrationRequestTransaction workRegistration;

	@Test
	void listsWorksWaitingForReview() throws Exception {
		Fixture fixture = reviewNeededWork("queued");

		// 인덱스로 집지 않는다. 다른 테스트가 남긴 검수 대기 작품이 앞에 올 수 있다.
		// 걸러낸 경로는 목록을 돌려주므로 contains 로 받는다.
		String item = "$.data.items[?(@.workId == '%d')]".formatted(fixture.workId());

		mockMvc.perform(get("/api/admin/works").param("tab", "pending")
					.with(authentication(admin())))
				.andExpect(status().isOk())
				.andExpect(jsonPath(item).exists())
				.andExpect(jsonPath(item + ".creator.handle").value(contains("u" + fixture.creatorId())))
				.andExpect(jsonPath(item + ".source").value(contains("UPLOAD")))
				.andExpect(jsonPath("$.data.counts.pending").value(greaterThanOrEqualTo(1)))
				// 이의신청 표가 없다. 0 이 사실이다
				.andExpect(jsonPath("$.data.counts.appeal").value(0));
	}

	/**
	 * 승인하면 AI 태그가 {@code artwork_tags} 로 옮겨간다.
	 *
	 * <p>보류 중에는 사용자가 고른 화풍(`USER`)만 달려 있고 AI 가 고른 것은
	 * {@code ai_analysis_job_tags} 에만 있다. 이 전환이 없으면 온체인 등록이 안 된다.
	 */
	@Test
	void approvingPublishesTheWorkAndAppliesAnalysisTags() throws Exception {
		Fixture fixture = reviewNeededWork("approved");

		mockMvc.perform(post("/api/admin/works/{workId}/decide", fixture.workId())
					.with(authentication(admin()))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"approved": true, "reason": null, "note": "직접 확인함"}
							"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.decision.approved").value(true))
				.andExpect(jsonPath("$.data.decision.note").value("직접 확인함"));

		entityManager.flush();

		String status = jdbcClient.sql("SELECT status FROM artworks WHERE id = :id")
				.param("id", fixture.workId())
				.query(String.class)
				.single();
		Assertions.assertThat(status).isEqualTo("ACTIVE");

		Map<String, Object> primary = jdbcClient.sql("""
				SELECT tag_id, source FROM artwork_tags
				WHERE artwork_id = :id AND primary_style = true
				""")
				.param("id", fixture.workId())
				.query()
				.singleRow();
		Assertions.assertThat(primary)
				.containsEntry("tag_id", fixture.aiStyleTagId())
				.containsEntry("source", "AI");
	}

	/**
	 * 승인한 작품이 WorkRegistry 온체인 등록 후보가 된다.
	 *
	 * <p><b>태그를 옮기는 것만으로는 부족하다.</b> 관리자가 승인해도 잡의 moderation 칸은
	 * {@code failed/review} 로 남는다 — 사람이 승인한 것은 작품이지 잡이 아니다. 등록 조건이
	 * 모델 판정만 본다면 배포 기본값({@code engine=clip})에서는 영영 아무것도 등록되지 않는다.
	 */
	@Test
	void approvedWorkBecomesEligibleForOnchainRegistration() throws Exception {
		Fixture fixture = reviewNeededWork("eligible");
		jdbcClient.sql("UPDATE users SET wallet_address = :w WHERE id = :id")
				.param("w", "0x" + "1".repeat(40))
				.param("id", fixture.creatorId())
				.update();

		Assertions.assertThat(workRegistration.isEligible(fixture.workId()))
				.as("검수 대기 중에는 후보가 아니다")
				.isFalse();

		mockMvc.perform(post("/api/admin/works/{workId}/decide", fixture.workId())
					.with(authentication(admin())).with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"approved": true, "reason": null, "note": ""}
							"""))
				.andExpect(status().isOk());

		entityManager.flush();
		entityManager.clear();

		Assertions.assertThat(workRegistration.isEligible(fixture.workId()))
				.as("승인하면 사람이 통과시킨 것으로 보고 후보가 된다")
				.isTrue();
	}

	/** 반려한 작품은 후보가 아니다. 공개되지 않으므로 당연하지만 조건이 느슨해지면 새기 쉽다. */
	@Test
	void rejectedWorkNeverBecomesEligible() throws Exception {
		Fixture fixture = reviewNeededWork("ineligible");
		jdbcClient.sql("UPDATE users SET wallet_address = :w WHERE id = :id")
				.param("w", "0x" + "2".repeat(40))
				.param("id", fixture.creatorId())
				.update();

		mockMvc.perform(post("/api/admin/works/{workId}/decide", fixture.workId())
					.with(authentication(admin())).with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"approved": false, "reason": "HATE", "note": ""}
							"""))
				.andExpect(status().isOk());

		entityManager.flush();
		entityManager.clear();

		Assertions.assertThat(workRegistration.isEligible(fixture.workId())).isFalse();
	}

	@Test
	void rejectingRecordsTheReasonAndHidesTheWork() throws Exception {
		Fixture fixture = reviewNeededWork("rejected");

		mockMvc.perform(post("/api/admin/works/{workId}/decide", fixture.workId())
					.with(authentication(admin()))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"approved": false, "reason": "SEXUAL", "note": "선정성"}
							"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.decision.approved").value(false))
				.andExpect(jsonPath("$.data.decision.reason").value("SEXUAL"));

		entityManager.flush();

		String status = jdbcClient.sql("SELECT status FROM artworks WHERE id = :id")
				.param("id", fixture.workId())
				.query(String.class)
				.single();
		Assertions.assertThat(status).isEqualTo("REJECTED");
	}

	/** 사유 없는 반려는 받지 않는다. 창작자에게 보낼 말이 없어지기 때문이다. */
	@Test
	void refusesToRejectWithoutAReason() throws Exception {
		Fixture fixture = reviewNeededWork("noreason");

		mockMvc.perform(post("/api/admin/works/{workId}/decide", fixture.workId())
					.with(authentication(admin()))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"approved": false, "reason": null, "note": ""}
							"""))
				.andExpect(status().isBadRequest());
	}

	/** 이미 처리한 작품은 다시 판정하지 않는다. 공개된 작품을 조용히 내리는 길을 두지 않는다. */
	@Test
	void refusesToDecideTwice() throws Exception {
		Fixture fixture = reviewNeededWork("twice");
		String body = """
				{"approved": true, "reason": null, "note": ""}
				""";

		mockMvc.perform(post("/api/admin/works/{workId}/decide", fixture.workId())
					.with(authentication(admin())).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isOk());

		mockMvc.perform(post("/api/admin/works/{workId}/decide", fixture.workId())
					.with(authentication(admin())).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isConflict());
	}

	@Test
	void deniesNonAdmins() throws Exception {
		var user = new UsernamePasswordAuthenticationToken(
				new TestPrincipal(1L), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

		mockMvc.perform(get("/api/admin/works").with(authentication(user)))
				.andExpect(status().isForbidden());
	}

	/* ── fixture ───────────────────────────────────────────── */

	private record Fixture(long workId, long creatorId, long aiStyleTagId) {
	}

	/**
	 * 호출마다 다른 닉네임을 쓴다. 고정하면 한 테스트에서 두 번 부르는 순간
	 * {@code uk_users_nickname_normalized} 에 걸린다 — 두 번 판정을 막는 테스트가 실제로 그렇다.
	 * 메서드마다 인스턴스가 새로 생기므로 이 수는 테스트 하나 안에서만 올라간다.
	 */
	private int adminSeq;

	private UsernamePasswordAuthenticationToken admin() {
		long adminId = jdbcClient.sql("""
				INSERT INTO users (nickname, role) VALUES (:nickname, 'ADMIN') RETURNING id
				""")
				.param("nickname", "admin-" + (++adminSeq))
				.query(Long.class)
				.single();
		return new UsernamePasswordAuthenticationToken(
				new TestPrincipal(adminId), null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
	}

	/**
	 * 검수 대기 작품 하나. AI 가 고른 화풍은 {@code ai_analysis_job_tags} 에만 있고
	 * {@code artwork_tags} 에는 사용자가 고른 화풍이 있다 — 보류된 작품의 실제 모습이다.
	 */
	private Fixture reviewNeededWork(String nickname) {
		long creatorId = jdbcClient.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", nickname)
				.query(Long.class)
				.single();
		List<Long> styles = jdbcClient.sql("""
				SELECT id FROM tags WHERE category = 'STYLE' AND active = true ORDER BY id LIMIT 2
				""")
				.query(Long.class)
				.list();
		long userStyleTagId = styles.get(0);
		long aiStyleTagId = styles.get(1);

		long workId = jdbcClient.sql("""
				INSERT INTO artworks (
				    creator_id, title, origin, status, image_object_key, image_original_filename,
				    image_content_type, image_size_bytes, image_width, image_height,
				    image_sha256_hash, image_keccak256_hash, upload_expires_at, upload_completed_at,
				    declared_style_tag_id
				)
				VALUES (:creatorId, '검수 대기', 'UPLOADED', 'REVIEW_NEEDED', :key, 'image.png',
				        'image/png', 4096, 1024, 1024, :sha, :keccak,
				        CURRENT_TIMESTAMP - INTERVAL '1 hour', CURRENT_TIMESTAMP, :styleId)
				RETURNING id
				""")
				.param("creatorId", creatorId)
				.param("key", "works/" + nickname + "/image.png")
				// 해시는 소문자 16진수 64자여야 한다(ck_artworks_image_*_hash).
				// 창작자마다 달라야 중복 검사에 걸리지 않는다.
				.param("sha", hash(nickname, 'a'))
				.param("keccak", hash(nickname, 'b'))
				.param("styleId", userStyleTagId)
				.query(Long.class)
				.single();

		jdbcClient.sql("""
				INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)
				VALUES (:workId, :tagId, true, 'USER')
				""")
				.param("workId", workId)
				.param("tagId", userStyleTagId)
				.update();

		long jobId = jdbcClient.sql("""
				INSERT INTO ai_analysis_jobs (
				    artwork_id, revision, request_id, status, tagging_status, moderation_status,
				    moderation_decision, mock_result, completed_at, response_payload
				)
				VALUES (:workId, 1, gen_random_uuid(), 'SUCCEEDED', 'ok', 'failed', 'review', false,
				        CURRENT_TIMESTAMP,
				        '{"moderation":{"scores":{"sexual":0.42,"violence":0.1,"hate":0.0}}}'::jsonb)
				RETURNING id
				""")
				.param("workId", workId)
				.query(Long.class)
				.single();

		jdbcClient.sql("""
				INSERT INTO ai_analysis_job_tags (analysis_job_id, tag_id, axis, confidence)
				VALUES (:jobId, :tagId, 'STYLE', 0.9100)
				""")
				.param("jobId", jobId)
				.param("tagId", aiStyleTagId)
				.update();

		return new Fixture(workId, creatorId, aiStyleTagId);
	}

	private static String hash(String seed, char fill) {
		String prefix = Integer.toHexString(seed.hashCode() & 0xffffff);
		return (prefix + String.valueOf(fill).repeat(64)).substring(0, 64);
	}

	public record TestPrincipal(Long userId) implements com.ssafy.aicc.common.security.AuthenticatedPrincipal {
	}
}
