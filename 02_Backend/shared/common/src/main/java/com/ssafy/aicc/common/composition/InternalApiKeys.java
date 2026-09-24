package com.ssafy.aicc.common.composition;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/** 조립 조각 내부 API 의 키 확인. 키는 컨트롤러 메서드 안에서 본다 — 다른 내부 API 와 같은 규칙이다 */
public final class InternalApiKeys {

	private InternalApiKeys() {
	}

	/** 키가 비었으면 기동을 막는다. 조각 API 는 켠 서비스에서만 만든다 */
	public static byte[] required(String key, String what) {
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for " + what);
		}
		return key.getBytes(StandardCharsets.UTF_8);
	}

	public static void check(byte[] expected, String presented) {
		if (presented == null || !MessageDigest.isEqual(expected, presented.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
	}
}
