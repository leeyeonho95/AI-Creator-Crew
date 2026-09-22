package com.ssafy.aicc.artwork.error;

import org.springframework.http.HttpStatus;

import com.ssafy.aicc.common.error.ErrorCode;

public enum ArtworkErrorCode implements ErrorCode {

	UPLOAD_EXPIRED(HttpStatus.GONE, "업로드 가능 시간이 만료되었습니다."),
	UPLOAD_ALREADY_COMPLETED(HttpStatus.CONFLICT, "이미 업로드가 완료된 작품입니다."),
	UPLOAD_NOT_REFRESHABLE(HttpStatus.CONFLICT, "업로드 URL을 재발급할 수 없는 작품 상태입니다."),
	UPLOAD_OBJECT_NOT_FOUND(HttpStatus.CONFLICT, "업로드된 이미지 파일을 찾을 수 없습니다."),
	UPLOAD_DECLARATION_MISMATCH(HttpStatus.CONFLICT, "업로드된 파일이 사전 등록 정보와 일치하지 않습니다."),
	FILE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "이미지 파일은 10MB 이하여야 합니다."),
	UNSUPPORTED_IMAGE_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "PNG, JPEG, WebP 이미지만 업로드할 수 있습니다."),
	INVALID_IMAGE(HttpStatus.BAD_REQUEST, "올바른 이미지 파일이 아닙니다."),
	IMAGE_TOO_SMALL(HttpStatus.BAD_REQUEST, "이미지의 짧은 변은 1024px 이상이어야 합니다."),
	DUPLICATE_CONTENT(HttpStatus.CONFLICT, "이미 등록한 이미지입니다."),
	ANALYSIS_NOT_RETRYABLE(HttpStatus.CONFLICT, "재시도할 수 있는 AI 분석 실패가 아닙니다."),
	REVIEW_NOT_PENDING(HttpStatus.CONFLICT, "검수 대기 중인 작품이 아닙니다."),
	AI_ANALYSIS_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "AI 분석 기능이 현재 비활성화되어 있습니다.");

	private final HttpStatus status;
	private final String message;

	ArtworkErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

	@Override
	public String code() {
		return name();
	}

	@Override
	public HttpStatus status() {
		return status;
	}

	@Override
	public String message() {
		return message;
	}
}
