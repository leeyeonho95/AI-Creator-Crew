package com.ssafy.aicc.artwork.client;

import tools.jackson.databind.JsonNode;

/** Validated fields for decisions and the untouched FastAPI payload for audit. */
public record AiAnalysisResult(AiAnalysisResponse response, JsonNode rawPayload) {
}
