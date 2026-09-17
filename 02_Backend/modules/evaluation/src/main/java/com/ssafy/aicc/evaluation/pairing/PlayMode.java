package com.ssafy.aicc.evaluation.pairing;

/**
 * 투표 방식(VOT-02). 추첨 규칙 위에 얹는 후보 필터다.
 */
public enum PlayMode {

	/** 전체 풀. 가중 추첨과 격차 분포를 그대로 적용한다. */
	RECOMMENDED,

	/** 최근 등록 작품으로 후보를 제한한다. */
	RECENT,

	/** Rating 상위 구간으로 후보를 제한한다. */
	TOP
}
