package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 작품 이벤트(MSA 3a, V37). 쓰는 쪽이 누구든(JPA·raw SQL) 커밋 시점 트리거가 {@code artwork_outbox} 에
 * 한 트랜잭션당 한 이벤트를, 그 트랜잭션의 마지막 상태로 남기는가.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ArtworkEventOutboxTests {

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private TransactionTemplate tx;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private MockMvc mockMvc;

	private long creatorId;
	private long artworkId;
	private long styleA;
	private long styleB;
	private long hashtagId;

	@BeforeEach
	void seed() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		creatorId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "ev" + suffix).query(Long.class).single();
		List<Long> styles = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' AND active = true ORDER BY id LIMIT 2")
				.query(Long.class).list();
		styleA = styles.get(0);
		styleB = styles.get(1);
		hashtagId = jdbc.sql("INSERT INTO tags (category, code, display_name) VALUES ('HASHTAG', :c, :d) RETURNING id")
				.param("c", "ev-" + suffix).param("d", "노을" + suffix.substring(0, 3)).query(Long.class).single();
		artworkId = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, status, origin, hidden, image_object_key, image_content_type, image_size_bytes,
				    image_width, image_height, image_sha256_hash, upload_expires_at, upload_completed_at)
				VALUES (:creatorId, '저녁', 'ANALYSIS_PENDING', 'UPLOADED', false, :key, 'image/png', 1048576, 1024, 1024,
				        :hash, CURRENT_TIMESTAMP + INTERVAL '15 minutes', CURRENT_TIMESTAMP)
				RETURNING id
				""").param("creatorId", creatorId).param("key", "works/ev/" + suffix + ".png")
				.param("hash", "%064x".formatted(Math.abs(suffix.hashCode()))).query(Long.class).single();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source) VALUES (:a, :t, true, 'USER')")
				.param("a", artworkId).param("t", styleA).update();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source) VALUES (:a, :t, false, 'USER')")
				.param("a", artworkId).param("t", hashtagId).update();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM artworks WHERE id = :id").param("id", artworkId).update();
		jdbc.sql("DELETE FROM artwork_outbox WHERE aggregate_id = :id").param("id", Long.toString(artworkId)).update();
		jdbc.sql("DELETE FROM artwork_event_state WHERE artwork_id = :id").param("id", artworkId).update();
		jdbc.sql("DELETE FROM tags WHERE id = :id").param("id", hashtagId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", creatorId).update();
	}

	/** 공개 전 단계(업로드·분석·검수)끼리의 변화는 받는 쪽과 무관하다 — 알리지 않는다 */
	@Test
	void staysSilentBeforePublication() {
		setStatus("REVIEW_NEEDED");
		setStatus("REJECTED");

		assertThat(events()).isEmpty();
	}

	/** 공개되면 activated 하나. payload 는 스냅샷 전체(대표 화풍·해시태그 포함)와 버전 1 이다 */
	@Test
	void announcesActivationWithTheFullSnapshot() {
		setStatus("ANALYSIS_PENDING");
		setStatus("ACTIVE");

		List<Event> events = events();
		assertThat(events).hasSize(1);
		Event activated = events.get(0);
		assertThat(activated.type()).isEqualTo("artwork.activated.v1");
		assertThat(activated.eventId()).isEqualTo("artwork:" + artworkId + ":1");
		assertThat(activated.payload().get("version").asLong()).isEqualTo(1);
		assertThat(activated.payload().get("creatorId").asString()).isEqualTo(Long.toString(creatorId));
		assertThat(activated.payload().get("primaryStyleId").asString()).isEqualTo(Long.toString(styleA));
		assertThat(activated.payload().get("hashtags").get(0).asString()).startsWith("노을");
		assertThat(activated.payload().get("deleted").asBoolean()).isFalse();
		assertThat(activated.payload().get("publicPrompt").isNull()).isTrue();
	}

	/** 한 트랜잭션에서 여러 행을 바꿔도(대표 화풍 교체 = 두 행) 이벤트는 마지막 상태로 하나다 */
	@Test
	void writesOneEventPerTransactionWithTheFinalState() {
		setStatus("ACTIVE");
		tx.executeWithoutResult(status -> {
			jdbc.sql("UPDATE artwork_tags SET primary_style = false WHERE artwork_id = :a AND tag_id = :t")
					.param("a", artworkId).param("t", styleA).update();
			jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source) VALUES (:a, :t, true, 'USER')")
					.param("a", artworkId).param("t", styleB).update();
			jdbc.sql("DELETE FROM artwork_tags WHERE artwork_id = :a AND tag_id = :t")
					.param("a", artworkId).param("t", styleA).update();
		});

		List<Event> events = events();
		assertThat(events).extracting(Event::type)
				.containsExactly("artwork.activated.v1", "artwork.primary-style-changed.v1");
		assertThat(events.get(1).payload().get("primaryStyleId").asString()).isEqualTo(Long.toString(styleB));
		assertThat(events.get(1).payload().get("version").asLong()).isEqualTo(2);
	}

	/** 소유자가 API(JPA)로 숨기면 visibility-changed. 쓰는 쪽이 JPA 여도 같은 트리거가 잡는다 */
	@Test
	void catchesJpaWritersThroughTheApi() throws Exception {
		setStatus("ACTIVE");
		mockMvc.perform(post("/api/users/me/works/{id}/hidden", artworkId).with(csrf()).with(authentication(owner()))
						.contentType(MediaType.APPLICATION_JSON).content("{\"isHidden\":true}"))
				.andExpect(status().isOk());

		List<Event> events = events();
		assertThat(events).extracting(Event::type)
				.containsExactly("artwork.activated.v1", "artwork.visibility-changed.v1");
		assertThat(events.get(1).payload().get("hidden").asBoolean()).isTrue();
	}

	/** 스냅샷에 없는 값만 바뀌면 이벤트가 없다. 프롬프트는 공개일 때만 싣고, 해시태그 이름 변경도 따라간다 */
	@Test
	void followsPromptVisibilityAndHashtagRenamesButIgnoresOtherColumns() {
		setStatus("ACTIVE");
		jdbc.sql("UPDATE artworks SET updated_at = CURRENT_TIMESTAMP + INTERVAL '1 minute' WHERE id = :id")
				.param("id", artworkId).update();
		assertThat(events()).hasSize(1);

		jdbc.sql("""
				INSERT INTO artwork_generation_metadata (artwork_id, prompt, model_name, prompt_visibility)
				VALUES (:id, '노을 지는 바다', 'test-model', 'PRIVATE')
				""").param("id", artworkId).update();
		assertThat(events()).hasSize(1);

		jdbc.sql("UPDATE artwork_generation_metadata SET prompt_visibility = 'PUBLIC' WHERE artwork_id = :id")
				.param("id", artworkId).update();
		jdbc.sql("UPDATE tags SET display_name = :d WHERE id = :id")
				.param("d", "새노을" + artworkId).param("id", hashtagId).update();

		List<Event> events = events();
		assertThat(events).extracting(Event::type)
				.containsExactly("artwork.activated.v1", "artwork.updated.v1", "artwork.updated.v1");
		assertThat(events.get(1).payload().get("publicPrompt").asString()).isEqualTo("노을 지는 바다");
		assertThat(events.get(2).payload().get("hashtags").get(0).asString()).isEqualTo("새노을" + artworkId);
	}

	/** 철회와 삭제는 withdrawn. 삭제는 마지막 스냅샷에 deleted 를 붙여 보낸다 */
	@Test
	void announcesWithdrawalAndDeletion() {
		setStatus("ACTIVE");
		setStatus("WITHDRAWN");
		setStatus("ACTIVE");
		jdbc.sql("DELETE FROM artworks WHERE id = :id").param("id", artworkId).update();

		List<Event> events = events();
		assertThat(events).extracting(Event::type).containsExactly(
				"artwork.activated.v1", "artwork.withdrawn.v1", "artwork.activated.v1", "artwork.withdrawn.v1");
		assertThat(events.get(3).payload().get("deleted").asBoolean()).isTrue();
		assertThat(events.get(3).payload().get("version").asLong()).isEqualTo(4);
	}

	/** 같은 작품을 동시에 바꿔도 버전이 겹치거나 빠지지 않는다 */
	@Test
	void numbersConcurrentChangesWithoutGaps() throws Exception {
		setStatus("ACTIVE");
		ExecutorService pool = Executors.newFixedThreadPool(6);
		try {
			List<Future<?>> futures = new ArrayList<>();
			for (int i = 0; i < 12; i++) {
				String title = "제목" + i;
				futures.add(pool.submit(() -> jdbc.sql("UPDATE artworks SET title = :t WHERE id = :id")
						.param("t", title).param("id", artworkId).update()));
			}
			for (Future<?> future : futures) {
				future.get();
			}
		} finally {
			pool.shutdown();
		}

		List<Long> versions = events().stream().map(event -> event.payload().get("version").asLong()).toList();
		assertThat(versions).isEqualTo(java.util.stream.LongStream.rangeClosed(1, versions.size()).boxed().toList());
		assertThat(versions).hasSize(13);
		String lastTitle = jdbc.sql("SELECT title FROM artworks WHERE id = :id").param("id", artworkId)
				.query(String.class).single();
		assertThat(events().getLast().payload().get("title").asString()).isEqualTo(lastTitle);
	}

	/**
	 * 두 트랜잭션이 두 작품을 반대 순서로 바꿔도 교착이 없다(V40). 커밋 때 작품 번호 순으로 상태 행을 잠근다.
	 * V37 처럼 바꾼 순서대로 잠그면 16건 중 7건이 deadlock 으로 실패했다(3a 검증).
	 */
	@Test
	void locksInArtworkOrderSoOppositeWritersDoNotDeadlock() throws Exception {
		setStatus("ACTIVE");
		long other = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, status, origin, hidden, image_object_key, image_content_type, image_size_bytes,
				    image_width, image_height, image_sha256_hash, upload_expires_at, upload_completed_at)
				SELECT creator_id, '다른 작품', 'ACTIVE', origin, false, image_object_key || '-2', image_content_type,
				       image_size_bytes, image_width, image_height, lpad('ff', 64, '0'), upload_expires_at, upload_completed_at
				  FROM artworks WHERE id = :id
				RETURNING id
				""").param("id", artworkId).query(Long.class).single();
		List<Long> hashtags = new ArrayList<>();
		for (int i = 0; i < 16; i++) {
			hashtags.add(jdbc.sql("INSERT INTO tags (category, code, display_name) VALUES ('HASHTAG', :c, :c) RETURNING id")
					.param("c", "lock-" + UUID.randomUUID().toString().substring(0, 8)).query(Long.class).single());
		}
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 8; round++) {
				java.util.concurrent.CyclicBarrier barrier = new java.util.concurrent.CyclicBarrier(2);
				long first = hashtags.get(round * 2);
				long second = hashtags.get(round * 2 + 1);
				Future<?> forward = pool.submit(() -> tagBoth(barrier, first, artworkId, other));
				Future<?> backward = pool.submit(() -> tagBoth(barrier, second, other, artworkId));
				forward.get();
				backward.get();
			}
			// 트랜잭션마다 한 건: 공개 1 + 태그 16
			assertThat(events()).hasSize(17);
		} finally {
			pool.shutdown();
			jdbc.sql("DELETE FROM artworks WHERE id = :id").param("id", other).update();
			jdbc.sql("DELETE FROM artwork_outbox WHERE aggregate_id = :id").param("id", Long.toString(other)).update();
			jdbc.sql("DELETE FROM artwork_event_state WHERE artwork_id = :id").param("id", other).update();
			jdbc.sql("DELETE FROM artwork_tags WHERE tag_id IN (:ids)").param("ids", hashtags).update();
			jdbc.sql("DELETE FROM tags WHERE id IN (:ids)").param("ids", hashtags).update();
		}
	}

	/**
	 * 지연 트리거를 즉시 모드로 돌려도 이벤트가 빠지지 않는다(V41). 같은 시점의 트리거는 이름순으로 돌아, 처리(flush)가
	 * 적기(mark)보다 앞이면 번호가 적히기 전에 처리해 버렸다(3b 검증).
	 */
	@Test
	void keepsEventsWhenConstraintsRunImmediately() {
		setStatus("ACTIVE");
		tx.executeWithoutResult(status -> {
			jdbc.sql("SET CONSTRAINTS ALL IMMEDIATE").update();
			jdbc.sql("UPDATE artworks SET title = '즉시' WHERE id = :id").param("id", artworkId).update();
		});
		assertThat(events()).extracting(Event::type).containsExactly("artwork.activated.v1", "artwork.updated.v1");
		assertThat(events().getLast().payload().get("title").asString()).isEqualTo("즉시");
	}

	/** 스냅샷에 안 들어가는 태그(화풍 이름)를 고치면 트리거가 작품을 다시 보지 않는다 */
	@Test
	void ignoresRenamesOfTagsOutsideTheSnapshot() {
		setStatus("ACTIVE");
		String original = jdbc.sql("SELECT display_name FROM tags WHERE id = :id").param("id", styleA)
				.query(String.class).single();
		try {
			jdbc.sql("UPDATE tags SET display_name = :d WHERE id = :id").param("d", original + "*").param("id", styleA)
					.update();
		} finally {
			jdbc.sql("UPDATE tags SET display_name = :d WHERE id = :id").param("d", original).param("id", styleA)
					.update();
		}
		assertThat(events()).hasSize(1);
	}

	private void tagBoth(java.util.concurrent.CyclicBarrier barrier, long tagId, long firstArtwork, long secondArtwork) {
		tx.executeWithoutResult(status -> {
			insertTag(firstArtwork, tagId);
			try {
				barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
			insertTag(secondArtwork, tagId);
		});
	}

	private void insertTag(long artwork, long tagId) {
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source) VALUES (:a, :t, false, 'USER')")
				.param("a", artwork).param("t", tagId).update();
	}

	// ── 거들기 ──────────────────────────────────────────────

	private void setStatus(String status) {
		jdbc.sql("UPDATE artworks SET status = :s WHERE id = :id").param("s", status).param("id", artworkId).update();
	}

	private List<Event> events() {
		return jdbc.sql("SELECT event_id, event_type, payload FROM artwork_outbox WHERE aggregate_id = :id ORDER BY id")
				.param("id", Long.toString(artworkId))
				.query((row, index) -> new Event(row.getString("event_id"), row.getString("event_type"),
						objectMapper.readTree(row.getString("payload"))))
				.list();
	}

	private UsernamePasswordAuthenticationToken owner() {
		return new UsernamePasswordAuthenticationToken(
				new AdminArtworkReviewApiTests.TestPrincipal(creatorId), null,
				List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}

	private record Event(String eventId, String type, JsonNode payload) {
	}
}
