package com.ssafy.aicc.studio.application;

/**
 * 워커가 성공이라 했는데 객체가 없다. 잡을 실패로 내려야 하는 상황이며,
 * 사용자 요청 처리 중이 아니라 큐 소비 중에 나므로 {@code BusinessException} 이 아니다.
 */
public class GeneratedObjectMissingException extends RuntimeException {

	public GeneratedObjectMissingException(String objectKey, Throwable cause) {
		super("생성물을 읽지 못했습니다: " + objectKey, cause);
	}
}
