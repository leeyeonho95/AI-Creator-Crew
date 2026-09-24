package com.ssafy.aicc.mentoring.port;

import java.util.List;

import com.ssafy.aicc.common.composition.MentorFragments.CreatorDetail;

/**
 * 멘토 찾기·프로필의 Evaluation 몫 — 성적 자격, 화풍별 성적, 대표작, 「내가 뽑은 횟수」, 배지(6단계 정책 2). 투표·레이팅은 Evaluation
 * 소유라 Mentoring 이 표를 읽지 않는다. app 단독이면 같은 프로세스 조회, mentoring-service 면 Evaluation 내부 API 다.
 *
 * <p>응답하지 않으면 503 {@code EXTERNAL_SERVICE_UNAVAILABLE} 이다 — 자격을 모르고 목록을 그리면 멘토가 아닌 사람이 섞이거나 빠진다.
 */
public interface MentorEvaluation {

	/** 성적으로 멘토 자격이 있는 창작자. {@code styleTagId} 를 주면 그 화풍에 자격이 있는 사람만 */
	List<Long> qualifiedCreators(Long styleTagId);

	/** 물은 순서대로 한 번씩. 성적이 없는 창작자도 빈 목록으로 온다 */
	List<CreatorDetail> details(List<Long> creatorIds, long viewerId, Long styleTagId, int perCreator, boolean badges);
}
