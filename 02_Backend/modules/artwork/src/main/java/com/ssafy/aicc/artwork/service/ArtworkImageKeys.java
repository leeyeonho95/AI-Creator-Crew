package com.ssafy.aicc.artwork.service;

/**
 * 파생 이미지의 objectKey 한 쌍.
 *
 * <p>둘 다 있거나 둘 다 없다. 파생은 한 번의 디코딩에서 같이 나오므로 하나만 있는 상태가 없고,
 * 그래서 읽는 쪽이 「어느 쪽이 있나」를 따질 필요가 없다.
 */
public record ArtworkImageKeys(String thumbObjectKey, String mediumObjectKey) {

	private static final ArtworkImageKeys NONE = new ArtworkImageKeys(null, null);

	/** 만들지 못했다. 읽는 쪽이 원본으로 떨어진다. */
	public static ArtworkImageKeys none() {
		return NONE;
	}

	public boolean isPresent() {
		return thumbObjectKey != null && mediumObjectKey != null;
	}
}
