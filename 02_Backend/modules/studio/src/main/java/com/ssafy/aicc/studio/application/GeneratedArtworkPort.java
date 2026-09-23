package com.ssafy.aicc.studio.application;

/**
 * 워커가 MinIO에 올린 그림을 작품으로 등록한다. 구현은 app의 어댑터가 맡는다 —
 * `artworks` 는 artwork 모듈의 표이고, 객체 읽기는 스토리지 어댑터의 일이다.
 */
public interface GeneratedArtworkPort {

	/**
	 * @throws GeneratedObjectMissingException 객체가 없거나 비어 있을 때. 워커가 「성공」이라
	 *         해도 객체 존재는 Spring이 확인한다(설계 문서 3절)
	 */
	StoredArtwork store(StoreGeneratedArtwork command);

	/**
	 * @param title  프롬프트에서 만든 제목. `artworks.title` 은 NOT NULL + 공백 금지다
	 * @param width  워커가 알려준 치수. 우리 레지스트리가 정한 값이라 그대로 믿는다
	 */
	record StoreGeneratedArtwork(
			long creatorId,
			String objectKey,
			String title,
			String prompt,
			String modelName,
			String seed,
			int width,
			int height
	) {
	}

	/**
	 * @param reused 같은 바이트의 작품이 이미 있어 그것을 가리킨 경우 true.
	 *               같은 seed·프롬프트로 다시 만들면 일어난다
	 */
	record StoredArtwork(long artworkId, boolean reused) {
	}
}
