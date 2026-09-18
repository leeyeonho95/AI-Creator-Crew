package com.ssafy.aicc.artwork.client;

import java.net.URI;

public interface AiAnalysisClient {

	AiHealthResponse health();

	AiVocabularyResponse vocabulary();

	AiAnalysisResponse analyze(URI imageUrl, String artworkId);
}
