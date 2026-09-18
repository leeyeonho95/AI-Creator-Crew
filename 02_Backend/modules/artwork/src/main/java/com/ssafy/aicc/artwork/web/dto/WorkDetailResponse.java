package com.ssafy.aicc.artwork.web.dto;

import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

public record WorkDetailResponse(
		String workId,
		String title,
		String mediumUrl,
		String originalUrl,
		int width,
		int height,
		CreatorResponse creator,
		String styleId,
		List<String> subStyleIds,
		List<String> hashtags,
		String description,
		Integer rating,
		int matchCount,
		Double winRate,
		Integer styleRank,
		PromptResponse prompt,
		String status,
		boolean isHidden,
		boolean isMine,
		OffsetDateTime createdAt
) {

	public record CreatorResponse(String userId, String nickname, String profileImage, boolean isMentor) {
	}

	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record PromptResponse(String visibility, String text, String model, String price) {
		public static PromptResponse publicPrompt(String text, String model) {
			return new PromptResponse("public", text, model, null);
		}

		public static PromptResponse forSale(BigInteger price) {
			return new PromptResponse("for_sale", null, null, price.toString());
		}

		public static PromptResponse privatePrompt() {
			return new PromptResponse("private", null, null, null);
		}
	}
}
