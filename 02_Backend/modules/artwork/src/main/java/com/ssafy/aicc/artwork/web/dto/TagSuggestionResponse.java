package com.ssafy.aicc.artwork.web.dto;

import com.ssafy.aicc.artwork.repository.TagSuggestionProjection;

public record TagSuggestionResponse(String tag, long count) {

	public static TagSuggestionResponse from(TagSuggestionProjection projection) {
		return new TagSuggestionResponse(projection.getTag(), projection.getWorkCount());
	}
}
