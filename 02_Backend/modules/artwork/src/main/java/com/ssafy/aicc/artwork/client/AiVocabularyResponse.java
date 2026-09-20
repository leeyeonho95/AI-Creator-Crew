package com.ssafy.aicc.artwork.client;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiVocabularyResponse(
		String version,
		List<Axis> axes,
		@JsonProperty("max_sub_tags") Integer maxSubTags,
		@JsonProperty("max_free_tags") Integer maxFreeTags,
		Moderation moderation
) {
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Axis(
			String name,
			String ko,
			String purpose,
			Boolean editable,
			@JsonProperty("max_tags") Integer maxTags,
			@JsonProperty("min_tags") Integer minTags,
			@JsonProperty("min_confidence") BigDecimal minConfidence,
			List<Entry> entries
	) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Entry(
			String code,
			String ko,
			Integer order,
			List<Entry> sub
	) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Moderation(
			List<ModerationCategory> categories,
			List<String> decisions,
			@JsonProperty("review_threshold") BigDecimal reviewThreshold,
			@JsonProperty("block_threshold") BigDecimal blockThreshold,
			Boolean editable,
			@JsonProperty("public") Boolean publicValue
	) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record ModerationCategory(String code, String ko) {
	}
}
