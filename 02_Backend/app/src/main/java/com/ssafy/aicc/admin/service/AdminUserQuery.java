package com.ssafy.aicc.admin.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import com.ssafy.aicc.identity.domain.UserSanctionStatus;

/**
 * 유저 목록 조회(SC-31).
 *
 * <p>사용자·제재는 Identity, 작품 수는 Artwork, 투표·레이팅은 Evaluation 소유라 각 주인이 준 조각을 모은다(결정 #37 §3.1).
 * 바탕 목록(Identity)이 없으면 503 이고, 통계 조각이 빠지면 그 칸을 비우고 {@link Listing#unavailable()} 에 적는다.
 */
public interface AdminUserQuery {

	/** 화면의 필터 칩. 프론트 {@code FILTERS} 의 키와 1:1 이다 - {@code blocked} 만 이름이 짧다. */
	enum Filter {
		ALL,
		REVIEW,
		BLOCKED,
		SUSPENDED
	}

	/** 검색어·필터로 거른 목록과 조건에 맞는 전체 수. 목록은 {@code limit} 으로 자른다 */
	Listing find(String keyword, Filter filter, int limit);

	/**
	 * 제재가 걸린 사람들. 대시보드의 「어뷰징 의심」이 쓴다.
	 *
	 * <p><b>제재가 없는 사람은 넣지 않는다.</b> 화면의 {@code AbuseSuspect.status} 가
	 * REVIEW·REWARD_BLOCKED·SUSPENDED 셋뿐이라 「아직 정상인데 의심스러운 사람」을 표현할 칸이
	 * 없다. 통과율이 낮다는 이유로 REVIEW 를 붙여 내보내면 걸지도 않은 제재를 건 것처럼 보인다.
	 *
	 * <p>그래서 자동 판정기(QLT-05·06)가 생기기 전까지 이 목록은 <b>관리자가 직접 건 제재</b>만
	 * 보여 준다. 의심스러운 사람을 찾는 일은 유저 관리 화면의 통과율·소요 시간이 맡는다.
	 */
	Listing findSanctioned(int limit);

	/** 한 명. 방금 제재한 유저를 돌려줄 때 쓴다. 통계 조각이 빠졌으면 {@link Listing#unavailable()} 에 적는다 */
	Optional<Listing> findOne(long userId);

	/**
	 * handle 로 사용자 id 를 찾는다. 제재 경로가 handle 로 들어오기 때문이다.
	 *
	 * <p>화면이 id 를 모른다. 목록이 내려보낸 handle 을 그대로 다시 보낸다.
	 */
	Optional<Long> findUserIdByHandle(String handle);

	/**
	 * @param total       조건에 맞는 전체 건수. 화면이 「N명」으로 쓴다 — 목록을 자르므로 {@code rows.size()} 로는 셀 수 없다
	 * @param unavailable 응답하지 않아 칸을 비운 조각({@code ARTWORK}·{@code EVALUATION})
	 */
	record Listing(List<Row> rows, long total, List<String> unavailable) {
	}

	/**
	 * @param goldPassRate 골드 스탠다드 통과율 0~1. <b>골드 쌍을 아직 못 만났으면 null 이다</b> -
	 *                     0 으로 내리면 화면이 「전부 틀렸다」로 읽는다
	 * @param secPerPair   쌍당 평균 초. 응답 시간이 없으면 null 이다
	 * @param note         판정 근거. 제재 이력이 없으면 null 이다
	 * @param works        작품 수. Artwork 조각이 응답하지 않았으면 null 이다(0 으로 지어내지 않는다)
	 * @param votes        투표 수. Evaluation 조각이 응답하지 않았으면 null 이다
	 */
	record Row(
			String handle,
			String nickname,
			OffsetDateTime joinedAt,
			Long works,
			Long votes,
			Double goldPassRate,
			Double secPerPair,
			UserSanctionStatus status,
			String note
	) {
	}
}
