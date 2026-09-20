package com.ssafy.aicc.artwork.web.dto;

import java.time.OffsetDateTime;
import java.util.List;

public record WorkAnalysisResponse(
		String workId,
		String artworkStatus,
		String jobStatus,
		int revision,
		String taggingStatus,
		String moderationDecision,
		boolean retryable,
		OffsetDateTime updatedAt,
		List<AppliedTag> tags
) {
	public record AppliedTag(String code, String name, String category, boolean primaryStyle) {
	}
}
