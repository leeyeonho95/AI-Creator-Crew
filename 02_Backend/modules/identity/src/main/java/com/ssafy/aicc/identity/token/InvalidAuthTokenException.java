package com.ssafy.aicc.identity.token;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

public class InvalidAuthTokenException extends BusinessException {

	public InvalidAuthTokenException(String message) {
		super(CommonErrorCode.UNAUTHENTICATED);
	}

	public InvalidAuthTokenException(String message, Throwable cause) {
		super(CommonErrorCode.UNAUTHENTICATED);
		initCause(cause);
	}
}
