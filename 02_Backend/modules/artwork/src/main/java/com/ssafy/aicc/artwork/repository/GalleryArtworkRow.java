package com.ssafy.aicc.artwork.repository;

import java.time.OffsetDateTime;

public record GalleryArtworkRow(
		Long id,
		String title,
		String imageObjectKey,
		int width,
		int height,
		Long styleId,
		Long creatorId,
		String creatorNickname,
		OffsetDateTime createdAt
) {
}
