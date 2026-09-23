package com.ssafy.aicc.artwork.remote;

import java.util.List;
import java.util.Optional;

import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.artwork.service.ArtworkRatingLookup.RatedPage;
import com.ssafy.aicc.artwork.service.ArtworkRatingLookup.RatingSummary;
import com.ssafy.aicc.artwork.service.ArtworkRatingLookup.Standing;

/**
 * Evaluation 내부 API 클라이언트(MSA 3b). 전환기에는 app 이, 4단계부터는 evaluation-service 가 답한다.
 * 실패는 {@code RestClientException}·{@code JacksonException} 그대로 올려 부른 쪽 어댑터가 화면별로 판단한다.
 */
class EvaluationRemoteClient {

	static final int STANDINGS_BATCH = 500;

	private final RestClient client;
	/** 열람권은 app(구매 확인과 함께)이 답한다. 4단계부터 Rating 과 주소가 다를 수 있다 */
	private final RestClient unlockClient;
	private final ObjectMapper objectMapper;

	EvaluationRemoteClient(RestClient client, RestClient unlockClient, ObjectMapper objectMapper) {
		this.client = client;
		this.unlockClient = unlockClient;
		this.objectMapper = objectMapper;
	}

	Rating rating(long artworkId) {
		JsonNode data = get(builder -> builder.path("/internal/v1/evaluation/artworks/{id}/rating").build(artworkId));
		JsonNode summary = data.get("summary");
		return new Rating(
				summary == null || summary.isNull()
						? Optional.empty() : Optional.of(objectMapper.treeToValue(summary, RatingSummary.class)),
				data.path("hasAnyMatch").asBoolean(false));
	}

	RatedPage rankEligible(Long styleTagId, List<String> hashtags, String cursor, int limit) {
		JsonNode data = get(builder -> {
			UriBuilder uri = builder.path("/internal/v1/evaluation/artworks/rank-eligible").queryParam("limit", limit);
			if (styleTagId != null) {
				uri.queryParam("styleTagId", styleTagId);
			}
			if (hashtags != null) {
				hashtags.forEach(tag -> uri.queryParam("hashtag", "{tag}"));
			}
			if (cursor != null) {
				uri.queryParam("cursor", "{cursor}");
			}
			return uri.build(expansions(hashtags, cursor));
		});
		return objectMapper.treeToValue(data, RatedPage.class);
	}

	/** 한 번에 {@value #STANDINGS_BATCH} 개씩 나눠 묻는다(Evaluation 내부 API 상한) */
	java.util.Map<Long, Standing> standings(java.util.Collection<Long> artworkIds, java.util.Collection<Long> rankIds) {
		java.util.Map<Long, Standing> standings = new java.util.LinkedHashMap<>();
		List<Long> ids = List.copyOf(artworkIds);
		for (int from = 0; from < ids.size(); from += STANDINGS_BATCH) {
			List<Long> batch = ids.subList(from, Math.min(ids.size(), from + STANDINGS_BATCH));
			List<Long> rank = rankIds.stream().filter(batch::contains).toList();
			JsonNode body = client.post()
					.uri("/internal/v1/evaluation/artworks/standings:batch-get")
					.body(java.util.Map.of("artworkIds", batch, "rankIds", rank))
					.retrieve()
					.body(JsonNode.class);
			JsonNode items = body == null ? null : body.path("data").get("items");
			if (items == null || !items.isArray()) {
				throw new IllegalStateException("evaluation internal API returned no standings");
			}
			for (JsonNode item : items) {
				standings.put(item.path("artworkId").asLong(), objectMapper.treeToValue(item, Standing.class));
			}
		}
		return standings;
	}

	boolean unlocked(long viewerId, long artworkId) {
		JsonNode data = get(unlockClient, builder -> builder.path("/internal/v1/prompt-unlocks/{artworkId}/buyers/{viewerId}")
				.build(artworkId, viewerId));
		return data.path("unlocked").asBoolean(false);
	}

	/** 태그·커서는 URI 템플릿 변수로 넘겨 인코딩을 맡긴다(태그에 &·# 가 들어 있어도 안전하게) */
	private static Object[] expansions(List<String> hashtags, String cursor) {
		List<Object> values = new java.util.ArrayList<>();
		if (hashtags != null) {
			values.addAll(hashtags);
		}
		if (cursor != null) {
			values.add(cursor);
		}
		return values.toArray();
	}

	private JsonNode get(java.util.function.Function<UriBuilder, java.net.URI> uri) {
		return get(client, uri);
	}

	private JsonNode get(RestClient target, java.util.function.Function<UriBuilder, java.net.URI> uri) {
		JsonNode body = target.get().uri(uri).retrieve().body(JsonNode.class);
		JsonNode data = body == null ? null : body.get("data");
		if (data == null || data.isNull()) {
			throw new IllegalStateException("evaluation internal API returned no data");
		}
		return data;
	}

	record Rating(Optional<RatingSummary> summary, boolean hasAnyMatch) {
	}
}
