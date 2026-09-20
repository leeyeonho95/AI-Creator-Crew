package com.ssafy.aicc.artwork.client;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiAnalysisResponse(
		@JsonProperty("schema_version") String schemaVersion,
		@JsonProperty("artwork_id") String artworkId,
		Tags tags,
		ComponentResult tagging,
		ModerationResult moderation,
		Model model,
		@JsonProperty("free_tags") List<String> freeTags,
		@JsonProperty("free_parent") String freeParent,
		@JsonProperty("free_tags_en") List<String> freeTagsEn,
		@JsonProperty("elapsed_ms") Integer elapsedMs,
		Map<String, Integer> timings,
		Boolean mock
) {
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Tags(
			List<TagResult> style,
			List<TagResult> subject,
			List<TagResult> mood
	) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record TagResult(String code, BigDecimal confidence, String parent) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record ComponentResult(String status, String error) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record ModerationResult(
			String status,
			String decision,
			Map<String, BigDecimal> scores,
			List<String> flags
	) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Model(String tagger, String moderator) {
	}
}
