package com.ssafy.aicc.evaluation.application;

/**
 * 투표 진행 중에 내려가는 비교 쌍. 블라인드 규칙(api.md 1절)상 작품마다 네 필드만 있고,
 * 창작자·Rating·태그·프롬프트는 어디에도 없다. 이 record를 서비스 경계에 두어 컨트롤러가
 * 실수로 다른 값을 실을 수 없게 한다.
 *
 * @param left  화면 왼쪽(a). 좌우는 발급 시 무작위로 정해졌다(VOT-06)
 * @param right 화면 오른쪽(b)
 */
public record BlindPair(String pairId, BlindArtwork left, BlindArtwork right) {

	public BlindPair {
		if (pairId == null || pairId.isBlank()) {
			throw new IllegalArgumentException("pairId must not be blank");
		}
		if (left == null || right == null) {
			throw new IllegalArgumentException("both sides must be present");
		}
	}

	/** 블라인드 작품 객체. {@code mediumUrl}은 수명이 짧은 Presigned URL이다. */
	public record BlindArtwork(long artworkId, String mediumUrl, int width, int height) {

		static BlindArtwork from(ArtworkSummary summary) {
			return new BlindArtwork(summary.artworkId(), summary.mediumUrl(), summary.width(), summary.height());
		}
	}
}
