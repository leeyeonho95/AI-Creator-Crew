package com.ssafy.aicc.studio.domain;

/** 생성 잡의 상태. `studio_generate_jobs.status` CHECK 와 같은 값이다. */
public enum StudioJobStatus {

	/** 큐에 넣었다. 홀드가 잡혀 있다. */
	QUEUED,

	/** 워커가 집었다. 지금은 결과가 올 때까지 QUEUED 에 머무르므로 쓰이지 않는다. */
	RUNNING,

	/**
	 * 워커가 성공을 알렸고 작품 등록을 기다린다(MSA 5단계, V45). 그림은 이미 있어 토큰을 잡고 있다. 등록이 끝나면
	 * SUCCEEDED, 재시도 한도를 넘기면 FAILED 다. 리퍼는 이 상태를 내리지 않는다.
	 */
	RESULT_RECEIVED,

	SUCCEEDED,
	FAILED,

	/** 리퍼가 데드라인을 넘긴 잡을 내린 것. 홀드는 풀렸다. */
	EXPIRED;

	public boolean isTerminal() {
		return this == SUCCEEDED || this == FAILED || this == EXPIRED;
	}

	/** 아직 정산되지 않은 채 토큰을 잡고 있는 상태. 가용 잔액 계산이 이것으로 뺀다. */
	public boolean holdsTokens() {
		return this == QUEUED || this == RUNNING || this == RESULT_RECEIVED || this == SUCCEEDED;
	}
}
