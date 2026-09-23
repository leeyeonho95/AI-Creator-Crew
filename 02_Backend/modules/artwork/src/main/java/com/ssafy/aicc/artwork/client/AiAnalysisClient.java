package com.ssafy.aicc.artwork.client;

import java.net.URI;

public interface AiAnalysisClient {

	AiHealthResponse health();

	AiVocabularyResponse vocabulary();

	AiAnalysisResult analyze(URI imageUrl, String artworkId);

	/**
	 * 저장소에 올리지 않은 이미지를 바이트째로 분석한다. 출품 전 확인 화면이 쓴다.
	 *
	 * @param requestId ML 이 되돌려줄 이름. 작품 id 가 아니어도 되지만 비어 있으면 안 된다
	 */
	AiAnalysisResult analyze(byte[] image, String filename, String contentType, String requestId);
}
