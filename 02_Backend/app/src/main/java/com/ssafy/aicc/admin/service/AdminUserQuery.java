package com.ssafy.aicc.admin.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import com.ssafy.aicc.admin.domain.UserSanctionStatus;

/**
 * 유저 목록 조회(SC-31).
 *
 * <p>모듈 경계를 넘는 집계라 JPA 로 짜지 않는다 - 사용자·작품·투표·레이팅이 각각 다른
 * 모듈에 있고 서로의 Entity 를 알지 못한다({@link ReviewQueueQuery} 와 같은 판단이다).
 */
public interface AdminUserQuery {

	/** 화면의 필터 칩. 프론트 {@code FILTERS} 의 키와 1:1 이다 - {@code blocked} 만 이름이 짧다. */
	enum Filter {
		ALL,
		REVIEW,
		BLOCKED,
		SUSPENDED
	}

	List<Row> find(String keyword, Filter filter, int limit);

	/** 한 명. 방금 제재한 유저를 돌려줄 때 쓴다. */
	Optional<Row> findOne(long userId);

	/**
	 * handle 로 사용자 id 를 찾는다. 제재 경로가 handle 로 들어오기 때문이다.
	 *
	 * <p>화면이 id 를 모른다. 목록이 내려보낸 handle 을 그대로 다시 보낸다.
	 */
	Optional<Long> findUserIdByHandle(String handle);

	/**
	 * 조건에 맞는 전체 건수. 화면이 「N명」으로 쓴다.
	 *
	 * <p>목록을 {@code limit} 으로 자르므로 {@code items.size()} 로는 셀 수 없다.
	 */
	long count(String keyword, Filter filter);

	/**
	 * @param goldPassRate 골드 스탠다드 통과율 0~1. <b>골드 쌍을 아직 못 만났으면 null 이다</b> -
	 *                     0 으로 내리면 화면이 「전부 틀렸다」로 읽는다
	 * @param secPerPair   쌍당 평균 초. 응답 시간이 없으면 null 이다
	 * @param note         판정 근거. 제재 이력이 없으면 null 이다
	 */
	record Row(
			String handle,
			String nickname,
			OffsetDateTime joinedAt,
			long works,
			long votes,
			Double goldPassRate,
			Double secPerPair,
			UserSanctionStatus status,
			String note
	) {
	}
}
