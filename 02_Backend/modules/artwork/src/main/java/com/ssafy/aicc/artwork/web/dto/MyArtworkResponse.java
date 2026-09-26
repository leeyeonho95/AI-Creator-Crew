package com.ssafy.aicc.artwork.web.dto;

import java.time.OffsetDateTime;

public record MyArtworkResponse(
		String workId,
		String title,
		String thumbUrl,
		int width,
		int height,
		String styleId,
		String status,
		Integer rating,
		int matchCount,
		Integer styleRank,
		boolean isHidden,
		OffsetDateTime createdAt
) {
}
