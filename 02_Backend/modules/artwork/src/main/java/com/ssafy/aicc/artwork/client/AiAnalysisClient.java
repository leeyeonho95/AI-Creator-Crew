package com.ssafy.aicc.artwork.client;

import java.net.URI;

public interface AiAnalysisClient {

	AiHealthResponse health();

	AiVocabularyResponse vocabulary();

	AiAnalysisResult analyze(URI imageUrl, String artworkId);

	/**
	 * 바이트를 직접 보내 분석한다. <b>등록 전 초안</b>에 쓴다.
	 *
	 * <p>{@link #analyze(URI, String)} 는 주소를 주고 ML 이 MinIO 에서 내려받게 한다 —
	 * 같은 이미지가 망을 두 번 흐르지 않아 등록된 작품에는 그쪽이 맞다. 그런데 초안에는
	 * <b>올라간 객체가 아직 없다.</b> 작품 행을 만들기 전에 화풍을 알려줘야 하는데
	 * (등록 화면이 대표 화풍을 적어야 한다), 그 시점에는 줄 주소가 없다.
	 *
	 * <p>ML 의 {@code /analyze} 가 {@code file} 파트를 이미 받는다. ML 은 바뀌지 않는다.
	 *
	 * @param filename  ML 로그와 오류 메시지에만 쓰인다. 비어 있어도 된다
	 * @param artworkId 초안에는 작품 id 가 없다. {@code draft-<uuid>} 를 만들어 넘긴다 —
	 *                  ML 이 그대로 되돌려주고 우리가 대조하므로 응답이 섞이지 않는다
	 */
	AiAnalysisResult analyze(byte[] image, String filename, String artworkId);

	/**
	 * 저장소에 올리지 않은 이미지를 바이트째로 분석한다. 출품 전 확인 화면이 쓴다.
	 *
	 * @param requestId ML 이 되돌려줄 이름. 작품 id 가 아니어도 되지만 비어 있으면 안 된다
	 */
	AiAnalysisResult analyze(byte[] image, String filename, String contentType, String requestId);
}
