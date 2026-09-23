package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.ssafy.aicc.artwork.outbox.ArtworkEventRelayTestAccess;

/**
 * 작품 이벤트가 같은 프로세스의 Evaluation 후보 읽기 모델까지 가는가(MSA 4단계, app 단독 배포의 길). 테스트 전용
 * 반영 트리거를 끄고 실제 relay 만으로 본다. 한 번에 여러 버전이 쌓여 있어도 마지막 상태로 맞고, outbox 행은 닫힌다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "aicc.artwork.outbox.fixed-delay=1h")
class ArtworkEventRelayTests {

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ApplicationContext context;

	private long creatorId;
	private long artworkId;
	private long styleId;

	@BeforeEach
	void seed() {
		jdbc.sql("ALTER TABLE artwork.artwork_outbox DISABLE TRIGGER test_mirror_artwork_event").update();
		jdbc.sql("UPDATE artwork_outbox SET status = 'DELIVERED', delivered_at = now(), next_attempt_at = NULL"
				+ " WHERE status = 'PENDING'").update();
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		creatorId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id").param("n", "rl" + suffix)
				.query(Long.class).single();
		styleId = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' AND active = true ORDER BY id LIMIT 1")
				.query(Long.class).single();
		artworkId = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, status, origin, hidden, image_object_key, image_content_type, image_size_bytes,
				    image_width, image_height, image_sha256_hash, upload_expires_at, upload_completed_at)
				VALUES (:creatorId, '릴레이', 'ANALYSIS_PENDING', 'UPLOADED', false, :key, 'image/png', 1048576, 1024, 1024,
				        :hash, now() + interval '15 minutes', now())
				RETURNING id
				""").param("creatorId", creatorId).param("key", "works/rl/" + suffix + ".png")
				.param("hash", (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", ""))
				.query(Long.class).single();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source) VALUES (:a, :t, true, 'AI')")
				.param("a", artworkId).param("t", styleId).update();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("ALTER TABLE artwork.artwork_outbox ENABLE TRIGGER test_mirror_artwork_event").update();
		jdbc.sql("DELETE FROM artworks WHERE id = :id").param("id", artworkId).update();
		jdbc.sql("DELETE FROM artwork_outbox WHERE aggregate_id = :id").param("id", Long.toString(artworkId)).update();
		jdbc.sql("DELETE FROM artwork_event_state WHERE artwork_id = :id").param("id", artworkId).update();
		jdbc.sql("DELETE FROM evaluation.artwork_event_inbox WHERE event_id LIKE :p")
				.param("p", "artwork:" + artworkId + ":%").update();
		jdbc.sql("DELETE FROM evaluation.candidate_artworks WHERE artwork_id = :id").param("id", artworkId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", creatorId).update();
	}

	@Test
	void carriesActivationToTheCandidateReadModel() {
		jdbc.sql("UPDATE artworks SET status = 'ACTIVE' WHERE id = :id").param("id", artworkId).update();
		assertThat(candidate()).isEmpty();

		ArtworkEventRelayTestAccess.deliverPending(context);

		Map<String, Object> row = candidate().orElseThrow();
		assertThat(row.get("status")).isEqualTo("ACTIVE");
		assertThat(((Number) row.get("creator_id")).longValue()).isEqualTo(creatorId);
		assertThat(((Number) row.get("primary_style_id")).longValue()).isEqualTo(styleId);
		assertThat(((Number) row.get("version")).longValue()).isEqualTo(1);
		assertThat(outboxStatuses()).containsOnly("DELIVERED");
	}

	/** 밀린 이벤트가 여럿이면 순서대로 반영해 마지막 상태가 된다. 삭제도 따라온다 */
	@Test
	void appliesABacklogInOrderAndFollowsDeletion() {
		jdbc.sql("UPDATE artworks SET status = 'ACTIVE' WHERE id = :id").param("id", artworkId).update();
		jdbc.sql("UPDATE artworks SET hidden = true, hidden_at = now() WHERE id = :id").param("id", artworkId).update();
		jdbc.sql("UPDATE artworks SET title = '바뀐 제목' WHERE id = :id").param("id", artworkId).update();

		ArtworkEventRelayTestAccess.deliverPending(context);

		Map<String, Object> row = candidate().orElseThrow();
		assertThat(row.get("hidden")).isEqualTo(true);
		assertThat(row.get("title")).isEqualTo("바뀐 제목");
		assertThat(((Number) row.get("version")).longValue()).isEqualTo(3);

		jdbc.sql("DELETE FROM artworks WHERE id = :id").param("id", artworkId).update();
		ArtworkEventRelayTestAccess.deliverPending(context);
		assertThat(candidate().orElseThrow().get("deleted")).isEqualTo(true);
		assertThat(outboxStatuses()).hasSize(4).containsOnly("DELIVERED");
	}

	/** 같은 이벤트를 다시 받거나 옛 버전이 늦게 와도 바뀌지 않는다 */
	@Test
	void ignoresReplaysAndOlderVersions() {
		jdbc.sql("UPDATE artworks SET status = 'ACTIVE' WHERE id = :id").param("id", artworkId).update();
		jdbc.sql("UPDATE artworks SET title = '둘째' WHERE id = :id").param("id", artworkId).update();
		ArtworkEventRelayTestAccess.deliverPending(context);

		// 첫 이벤트를 다시 PENDING 으로 돌려 재전달한다
		jdbc.sql("UPDATE artwork_outbox SET status = 'PENDING', delivered_at = NULL WHERE event_id = :e")
				.param("e", "artwork:" + artworkId + ":1").update();
		ArtworkEventRelayTestAccess.deliverPending(context);

		assertThat(candidate().orElseThrow().get("title")).isEqualTo("둘째");
	}

	private java.util.Optional<Map<String, Object>> candidate() {
		return jdbc.sql("SELECT * FROM evaluation.candidate_artworks WHERE artwork_id = :id").param("id", artworkId)
				.query().listOfRows().stream().findFirst();
	}

	private List<String> outboxStatuses() {
		return jdbc.sql("SELECT status FROM artwork_outbox WHERE aggregate_id = :id").param("id", Long.toString(artworkId))
				.query(String.class).list();
	}
}
