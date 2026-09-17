package com.ssafy.aicc.evaluation.domain;

/**
 * `play_sessions.status`. Redis의 {@code PlaySessionStatus}(ACTIVE/COMPLETED)와 이름이 다른 이유는
 * V6 migration이 이미 적용된 값이기 때문이다. 두 상태는 1:1로 대응한다.
 */
public enum PlaySessionProgress {
	IN_PROGRESS,
	COMPLETED
}
