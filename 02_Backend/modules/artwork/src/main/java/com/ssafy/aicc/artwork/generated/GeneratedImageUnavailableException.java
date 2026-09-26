package com.ssafy.aicc.artwork.generated;

/**
 * 생성물 객체를 읽을 수 없다 — 없거나, 비었거나, 치수를 알 수 없다. 부른 쪽(Studio)은 잡을 실패로 닫는다.
 */
public class GeneratedImageUnavailableException extends RuntimeException {

	private final String objectKey;

	public GeneratedImageUnavailableException(String objectKey, Throwable cause) {
		super("generated image is unavailable: " + objectKey, cause);
		this.objectKey = objectKey;
	}

	public String objectKey() {
		return objectKey;
	}
}
