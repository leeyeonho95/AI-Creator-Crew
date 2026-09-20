package com.ssafy.aicc.artwork.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiHealthResponse(
		Boolean ok,
		@JsonProperty("schema_version") String schemaVersion,
		String backend,
		Boolean loaded,
		Llm llm
) {
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Llm(String url, String model) {
	}
}
