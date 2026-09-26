package com.ssafy.aicc.evaluation.readmodel;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.artwork.LocalArtworkEventSink;

/**
 * 작품 이벤트를 Evaluation 후보 읽기 모델({@code evaluation.candidate_artworks}, V43)에 반영한다(MSA 4단계).
 * 투표 후보·게임 후보·작품 요약·랭킹이 artwork 표 대신 이 표를 읽는다.
 *
 * <p><b>멱등이다.</b> 같은 {@code eventId} 는 {@code artwork_event_inbox} 가 한 번만 들이고, 버전이 낮은 스냅샷은
 * 버린다. 종류는 보지 않는다 — payload 가 늘 스냅샷 전체라 버전만 비교하면 된다(결정 #14). 두 길로 받는다: 같은
 * 프로세스의 Artwork relay 는 {@link LocalArtworkEventSink} 로, 떨어진 artwork-service 는 {@code ArtworkEventInboxController} 로.
 */
@Component
public class CandidateArtworkProjection implements LocalArtworkEventSink {

	static final Set<String> EVENT_TYPES = Set.of("artwork.activated.v1", "artwork.visibility-changed.v1",
			"artwork.primary-style-changed.v1", "artwork.withdrawn.v1", "artwork.updated.v1");

	private final JdbcClient jdbc;
	private final ObjectMapper objectMapper;

	CandidateArtworkProjection(JdbcClient jdbc, ObjectMapper objectMapper) {
		this.jdbc = jdbc;
		this.objectMapper = objectMapper;
	}

	@Override
	public boolean accept(String eventId, String eventType, String payload) {
		Snapshot snapshot = parse(payload);
		if (!valid(eventId, eventType, snapshot)) {
			return false;
		}
		apply(eventId, eventType, snapshot);
		return true;
	}

	/** @return 이번 이벤트로 읽기 모델이 바뀌었으면 true. 이미 받았거나 더 새 버전이 있어 버렸으면 false */
	@Transactional
	public boolean apply(String eventId, String eventType, Snapshot snapshot) {
		int accepted = jdbc.sql("""
				INSERT INTO artwork_event_inbox (event_id, event_type) VALUES (:eventId, :eventType)
				ON CONFLICT (event_id) DO NOTHING
				""")
				.param("eventId", eventId)
				.param("eventType", eventType)
				.update();
		if (accepted == 0) {
			return false;
		}
		return jdbc.sql("""
				INSERT INTO candidate_artworks (
				    artwork_id, creator_id, status, hidden, deleted, origin, title, primary_style_id, hashtags,
				    hashtag_codes, public_prompt, image_object_key, thumb_object_key, medium_object_key, width, height,
				    created_at, version, updated_at)
				VALUES (
				    :artworkId, :creatorId, :status, :hidden, :deleted, :origin, :title, :primaryStyleId, :hashtags,
				    :hashtagCodes, :publicPrompt, :imageObjectKey, :thumbObjectKey, :mediumObjectKey, :width, :height,
				    :createdAt, :version, CURRENT_TIMESTAMP)
				ON CONFLICT (artwork_id) DO UPDATE SET
				    creator_id = EXCLUDED.creator_id, status = EXCLUDED.status, hidden = EXCLUDED.hidden,
				    deleted = EXCLUDED.deleted, origin = EXCLUDED.origin, title = EXCLUDED.title,
				    primary_style_id = EXCLUDED.primary_style_id, hashtags = EXCLUDED.hashtags,
				    hashtag_codes = EXCLUDED.hashtag_codes, public_prompt = EXCLUDED.public_prompt,
				    image_object_key = EXCLUDED.image_object_key, thumb_object_key = EXCLUDED.thumb_object_key,
				    medium_object_key = EXCLUDED.medium_object_key, width = EXCLUDED.width, height = EXCLUDED.height,
				    created_at = EXCLUDED.created_at, version = EXCLUDED.version, updated_at = CURRENT_TIMESTAMP
				WHERE candidate_artworks.version < EXCLUDED.version
				""")
				.param("artworkId", snapshot.artworkId())
				.param("creatorId", snapshot.creatorId())
				.param("status", snapshot.status())
				.param("hidden", snapshot.hidden())
				.param("deleted", snapshot.deleted())
				.param("origin", snapshot.origin())
				.param("title", snapshot.title())
				.param("primaryStyleId", snapshot.primaryStyleId())
				.param("hashtags", snapshot.hashtags().toArray(String[]::new))
				.param("hashtagCodes", snapshot.hashtagCodes().toArray(String[]::new))
				.param("publicPrompt", snapshot.publicPrompt())
				.param("imageObjectKey", snapshot.imageObjectKey())
				.param("thumbObjectKey", snapshot.thumbObjectKey())
				.param("mediumObjectKey", snapshot.mediumObjectKey())
				.param("width", snapshot.width())
				.param("height", snapshot.height())
				.param("createdAt", snapshot.createdAt())
				.param("version", snapshot.version())
				.update() == 1;
	}

	/** 깨진 JSON·빠진 필수 칸이면 null */
	public Snapshot parse(String payload) {
		try {
			JsonNode node = objectMapper.readTree(payload);
			if (node == null || !node.isObject()) {
				return null;
			}
			return new Snapshot(
					longOrNull(node, "artworkId"),
					longOrNull(node, "creatorId"),
					text(node, "status"),
					node.path("hidden").asBoolean(false),
					node.path("deleted").asBoolean(false),
					text(node, "origin"),
					text(node, "title"),
					longOrNull(node, "primaryStyleId"),
					strings(node.get("hashtags")),
					strings(node.get("hashtagCodes")),
					text(node, "publicPrompt"),
					text(node, "imageObjectKey"),
					text(node, "thumbObjectKey"),
					text(node, "mediumObjectKey"),
					node.hasNonNull("width") ? node.get("width").asInt() : null,
					node.hasNonNull("height") ? node.get("height").asInt() : null,
					node.hasNonNull("createdAt") ? OffsetDateTime.parse(node.get("createdAt").asString()) : null,
					node.hasNonNull("version") ? node.get("version").asLong() : -1);
		} catch (RuntimeException broken) {
			return null;
		}
	}

	/** 계약을 지키는가. 어기면 다시 보내도 같으므로 400 으로 돌려보낸다. 길이는 V43 열 크기다 */
	public static boolean valid(String eventId, String eventType, Snapshot snapshot) {
		return eventId != null && !eventId.isBlank() && eventId.length() <= 160
				&& EVENT_TYPES.contains(eventType)
				&& snapshot != null && snapshot.artworkId() != null && snapshot.artworkId() > 0
				&& snapshot.creatorId() != null && snapshot.status() != null && snapshot.status().length() <= 30
				&& snapshot.version() >= 0
				&& (snapshot.title() == null || snapshot.title().length() <= 150)
				&& (snapshot.origin() == null || snapshot.origin().length() <= 20)
				&& fits(snapshot.imageObjectKey()) && fits(snapshot.thumbObjectKey()) && fits(snapshot.mediumObjectKey());
	}

	private static boolean fits(String key) {
		return key == null || key.length() <= 1024;
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value == null || value.isNull() ? null : value.asString();
	}

	private static Long longOrNull(JsonNode node, String field) {
		String value = text(node, field);
		return value == null ? null : Long.parseLong(value);
	}

	private static List<String> strings(JsonNode array) {
		List<String> values = new ArrayList<>();
		if (array != null && array.isArray()) {
			array.forEach(item -> {
				if (item != null && !item.isNull()) {
					values.add(item.asString());
				}
			});
		}
		return values;
	}

	/** Artwork 스냅샷(V37·V43) 중 Evaluation 이 쓰는 칸. 공유 record 를 두지 않는다(§6.3 B2) */
	public record Snapshot(Long artworkId, Long creatorId, String status, boolean hidden, boolean deleted,
			String origin, String title, Long primaryStyleId, List<String> hashtags, List<String> hashtagCodes,
			String publicPrompt, String imageObjectKey, String thumbObjectKey, String mediumObjectKey, Integer width,
			Integer height, OffsetDateTime createdAt, long version) {
	}
}
