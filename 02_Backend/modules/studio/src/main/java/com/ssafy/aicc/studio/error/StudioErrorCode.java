package com.ssafy.aicc.studio.error;

import org.springframework.http.HttpStatus;

import com.ssafy.aicc.common.error.ErrorCode;

/**
 * 스튜디오 전용 오류 코드. <b>철자가 계약이다</b> — 프론트 `client.ts` 의 `CODE_MAP`·`KNOWN` 이
 * 이 값으로 화면 문구를 고르고, 목록에 없는 값은 전부 `UNKNOWN` 으로 떨어져
 * 「지금은 만들 수 없습니다」만 뜬다(설계 문서 8절).
 *
 * <p>그래서 여기에는 <b>프론트가 이미 아는 두 개만</b> 둔다. 나머지 상황은 공통 코드를 쓴다 —
 * 모델·잡을 못 찾으면 {@code RESOURCE_NOT_FOUND}, 지원하지 않는 조합이면 {@code VALIDATION_FAILED},
 * 큐가 죽었으면 {@code EXTERNAL_SERVICE_UNAVAILABLE} 이다.
 */
public enum StudioErrorCode implements ErrorCode {

	/** `details{required, balance}` 를 채우면 화면에 "토큰이 N개 모자랍니다"가 뜬다. */
	INSUFFICIENT_TOKEN(HttpStatus.CONFLICT, "토큰이 모자랍니다."),

	/** 정책이 정해지지 않아 지금은 쓰지 않는다. 프론트가 아는 철자라 자리를 남겨 둔다. */
	DAILY_QUOTA_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "오늘 만들 수 있는 양을 다 썼습니다.");

	private final HttpStatus status;
	private final String message;

	StudioErrorCode(HttpStatus status, String message) {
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
