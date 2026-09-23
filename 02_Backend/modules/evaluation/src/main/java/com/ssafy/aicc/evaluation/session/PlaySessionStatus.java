package com.ssafy.aicc.evaluation.session;

/** Redis 세션의 상태. 완료 뒤에는 발급·소비를 받지 않는다. */
public enum PlaySessionStatus {
	ACTIVE,
	COMPLETED
}
