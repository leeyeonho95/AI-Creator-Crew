package com.ssafy.aicc.artwork.web.dto;

public record GalleryWorkResponse(
		String workId,
		String title,
		String thumbUrl,
		int width,
		int height,
		String styleId,
		CreatorSummaryResponse creator
) {

	public record CreatorSummaryResponse(String userId, String nickname) {
	}
}
