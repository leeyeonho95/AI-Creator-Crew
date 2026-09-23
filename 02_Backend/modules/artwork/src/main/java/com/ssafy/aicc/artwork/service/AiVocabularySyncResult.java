package com.ssafy.aicc.artwork.service;

public record AiVocabularySyncResult(
		String taxonomyVersion,
		int createdCount,
		int updatedCount,
		int deactivatedCount,
		int activeCount
) {
}
