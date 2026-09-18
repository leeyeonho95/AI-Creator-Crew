package com.ssafy.aicc.evaluation.error;

import com.ssafy.aicc.common.error.ErrorDetails;

/**
 * `NOT_ENOUGH_ARTWORKS`의 details(api.md 6절). 프론트가 "작품 N장이 더 필요합니다"를 만들 수 있게
 * 현재 수와 필요한 수를 함께 준다. 공통 규칙대로 ID는 문자열이다.
 */
public record NotEnoughArtworksDetails(String styleTagId, int currentCount, int requiredCount)
		implements ErrorDetails {

	public static NotEnoughArtworksDetails of(long styleTagId, int currentCount, int requiredCount) {
		return new NotEnoughArtworksDetails(String.valueOf(styleTagId), currentCount, requiredCount);
	}
}
