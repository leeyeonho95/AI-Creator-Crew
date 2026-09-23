package com.ssafy.aicc.admin.service;

import java.time.Instant;

/**
 * 오늘 활동 요약(ADM-01).
 *
 * <p>네 표를 한 번에 세는 일이라 JPA 로 짜지 않는다. 사용자·작품·투표 세션·생성 잡이 각각
 * 다른 모듈에 있다.
 */
public interface AdminDashboardQuery {

	/** @param from KST 자정. 서비스가 계산해 넘긴다 */
	Today today(Instant from);

	record Today(long signups, long uploads, long sessions, long generates) {
	}
}
