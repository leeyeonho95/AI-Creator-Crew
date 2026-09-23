package com.ssafy.aicc.artwork.repository;

import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.List;

public record ArtworkDetailRow(
		Long id,
		String title,
		Long creatorId,
		String creatorNickname,
		boolean creatorMentor,
		String imageObjectKey,
		int width,
		int height,
		String description,
		Long primaryStyleId,
		List<String> subStyleIds,
		List<String> hashtags,
		String prompt,
		String modelName,
		String promptVisibility,
		BigInteger promptPriceRaw,
		OffsetDateTime createdAt,
		/** 창작자가 숨긴 작품. 창작자에게만 이 행이 나온다 — {@code findViewableById} 참조 */
		boolean hidden
) {
}
