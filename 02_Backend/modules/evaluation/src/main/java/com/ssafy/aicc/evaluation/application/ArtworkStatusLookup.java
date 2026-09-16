package com.ssafy.aicc.evaluation.application;

/**
 * 작품의 업로드 완료 여부를 묻는 포트. evaluation 모듈은 `artworks.status` 값을 알지 못하므로 app이 구현한다.
 *
 * <p>{@link ArtworkSummaryLookup}과 목적이 다르다. 그쪽은 화면에 보여 줄 수 있는 작품(`ACTIVE`, 비숨김)만
 * 돌려주므로 Rating 조회의 404 판정에는 쓸 수 없다. Rating은 내려간 작품과 숨긴 작품에도 공개한다(api.md 3.1).
 */
public interface ArtworkStatusLookup {

	/**
	 * 업로드가 끝난 작품인지. `ACTIVE`와 `WITHDRAWN`이 true다. 작품이 없거나 `UPLOAD_PENDING`·
	 * `UPLOAD_EXPIRED`면 false다. 숨김 여부는 보지 않는다.
	 */
	boolean isUploadCompleted(long artworkId);
}
