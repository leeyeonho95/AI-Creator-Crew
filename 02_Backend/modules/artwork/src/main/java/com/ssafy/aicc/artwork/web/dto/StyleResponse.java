package com.ssafy.aicc.artwork.web.dto;

import com.ssafy.aicc.artwork.repository.StyleCatalogProjection;

public record StyleResponse(
		String id,
		String name,
		String slug,
		int sortOrder,
		boolean isActive,
		long workCount
) {

	public static StyleResponse from(StyleCatalogProjection projection) {
		return new StyleResponse(
				projection.getId().toString(),
				projection.getName(),
				projection.getSlug(),
				projection.getSortOrder(),
				projection.isActive(),
				projection.getWorkCount()
		);
	}
}
