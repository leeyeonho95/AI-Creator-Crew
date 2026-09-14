package com.ssafy.aicc.artwork.web.dto;

import java.time.OffsetDateTime;
import java.util.Map;

public record PrepareWorkUploadResponse(String workId, String status, UploadResponse upload) {

	public record UploadResponse(
			String method,
			String url,
			OffsetDateTime expiresAt,
			Map<String, String> requiredHeaders
	) {
	}
}
