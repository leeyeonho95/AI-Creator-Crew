package com.ssafy.aicc.artwork.web.dto;

public record CompleteWorkUploadResponse(
		String workId,
		String status,
		String mediumUrl,
		int width,
		int height
) {
}
