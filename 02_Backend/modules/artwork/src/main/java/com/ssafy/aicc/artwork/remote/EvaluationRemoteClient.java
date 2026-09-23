package com.ssafy.aicc.artwork.remote;

import java.util.List;
import java.util.Optional;

import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.artwork.service.ArtworkRatingLookup.RatedPage;
import com.ssafy.aicc.artwork.service.ArtworkRatingLookup.RatingSummary;
import com.ssafy.aicc.artwork.service.MyArtworkQuery;

/**
 * Evaluation 내부 API 클라이언트(MSA 3b). 전환기에는 app 이, 4단계부터는 evaluation-service 가 답한다.
 * 실패는 {@code RestClientException}·{@code JacksonException} 그대로 올려 부른 쪽 어댑터가 화면별로 판단한다.
 */
class EvaluationRemoteClient {

	private final RestClient client;
	private final ObjectMapper objectMapper;

	EvaluationRemoteClient(RestClient client, ObjectMapper objectMapper) {
		this.client = client;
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

	MyArtworkQuery.Page submitted(long creatorId, Long styleId, MyArtworkQuery.Filter filter, int offset, int limit) {
		JsonNode data = get(builder -> {
			UriBuilder uri = builder.path("/internal/v1/evaluation/creators/{creatorId}/submitted-artworks")
					.queryParam("filter", filter.name())
					.queryParam("offset", offset)
					.queryParam("limit", limit);
			if (styleId != null) {
				uri.queryParam("styleId", styleId);
			}
			return uri.build(creatorId);
		});
		return objectMapper.treeToValue(data, MyArtworkQuery.Page.class);
	}

	boolean unlocked(long viewerId, long artworkId) {
		JsonNode data = get(builder -> builder.path("/internal/v1/prompt-unlocks/{artworkId}/buyers/{viewerId}")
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
		JsonNode body = client.get().uri(uri).retrieve().body(JsonNode.class);
		JsonNode data = body == null ? null : body.get("data");
		if (data == null || data.isNull()) {
			throw new IllegalStateException("evaluation internal API returned no data");
		}
		return data;
	}

	record Rating(Optional<RatingSummary> summary, boolean hasAnyMatch) {
	}
}
