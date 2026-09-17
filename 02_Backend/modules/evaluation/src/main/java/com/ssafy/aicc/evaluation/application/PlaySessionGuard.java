package com.ssafy.aicc.evaluation.application;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.error.EvaluationErrorCode;
import com.ssafy.aicc.evaluation.session.PlaySessionState;
import com.ssafy.aicc.evaluation.session.PlaySessionStatus;
import com.ssafy.aicc.evaluation.session.PlaySessionStore;

/**
 * 세션 접근 규칙. `next`와 `pick`이 같은 판정을 써야 해서 한곳에 둔다(api.md 2.4·2.5).
 * 없으면 410, 남의 세션이면 403, 완료된 세션이면 409다.
 */
@Component
public class PlaySessionGuard {

	private final PlaySessionStore store;

	public PlaySessionGuard(PlaySessionStore store) {
		this.store = store;
	}

	public PlaySessionState requireActive(String sessionId, long userId) {
		PlaySessionState session = requireOwned(sessionId, userId);
		if (session.status() == PlaySessionStatus.COMPLETED) {
			throw new BusinessException(EvaluationErrorCode.VOTE_SESSION_COMPLETED);
		}
		return session;
	}

	/** 완료 여부는 보지 않는다. `finish`는 이미 완료된 세션에도 같은 결과를 돌려줘야 해서 멱등이다. */
	public PlaySessionState requireOwned(String sessionId, long userId) {
		PlaySessionState session = store.find(sessionId)
				.orElseThrow(() -> new BusinessException(EvaluationErrorCode.VOTE_SESSION_EXPIRED));
		if (session.userId() != userId) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN);
		}
		return session;
	}
}
