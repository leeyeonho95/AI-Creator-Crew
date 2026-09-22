package com.ssafy.aicc.artwork.service;

import java.util.Optional;

import com.ssafy.aicc.artwork.client.AiAnalysisResult;

/**
 * 이미지 해시로 찾는 AI 분석 결과 캐시.
 *
 * <p><b>왜 있나.</b> 확인 화면이 출품 전에 한 번 분석하고, 출품 뒤 워커가 같은 그림을 또
 * 분석한다. ml 이 {@code uvicorn --workers 1} 에 CPU CLIP 이라 장당 0.8 초다 — 두 번 돌 이유가
 * 없다. 확인 화면이 넣어 둔 결과를 워커가 집어 가면 한 번으로 끝난다.
 *
 * <p><b>열쇠가 sha256 인 이유.</b> 업로드 때 이미 계산해 {@code artworks.image_sha256_hash} 에
 * 넣고 있고, 중복 업로드 검사도 같은 값으로 한다. 다른 사람이 같은 그림을 올려도 맞는데,
 * 같은 그림이면 같은 분류가 나오는 것이 옳다.
 *
 * <p><b>비어 있어도 된다.</b> 캐시는 빠르게 하는 장치이지 정답의 근거가 아니다. 못 찾거나
 * Redis 가 죽었으면 부르는 쪽은 원래대로 분석한다 — 구현은 예외를 밖으로 던지지 않는다.
 */
public interface AiAnalysisResultCache {

	Optional<AiAnalysisResult> find(String imageSha256);

	void put(String imageSha256, AiAnalysisResult result);
}
