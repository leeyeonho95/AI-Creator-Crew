package com.ssafy.aicc.artwork.service;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ClaimedAiAnalysisJob(
		long jobId,
		long artworkId,
		int revision,
		UUID requestId,
		int attempt,
		OffsetDateTime leaseUntil
) {
}
