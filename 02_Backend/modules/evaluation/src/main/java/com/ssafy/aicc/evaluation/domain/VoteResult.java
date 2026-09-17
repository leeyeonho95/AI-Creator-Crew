package com.ssafy.aicc.evaluation.domain;

/**
 * 투표 결과. 현재 API는 {@link #SELECTED}만 만든다. {@link #SKIPPED}는 스키마에만 남겨 둔 값이다
 * (2026-09-14 결정: 기능목록에 Skip이 없다).
 */
public enum VoteResult {
	SELECTED,
	SKIPPED
}
