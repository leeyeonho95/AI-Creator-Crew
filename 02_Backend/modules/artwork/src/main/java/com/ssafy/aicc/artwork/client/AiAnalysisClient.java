package com.ssafy.aicc.artwork.client;

import java.net.URI;

public interface AiAnalysisClient {

	AiHealthResponse health();

	AiVocabularyResponse vocabulary();

	AiAnalysisResult analyze(URI imageUrl, String artworkId);
}
