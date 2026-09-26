package com.ssafy.aicc.mentoring.service;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 멘토 찾기·프로필이 쓰는 읽기 전용 질의(SC-18 · SC-19). Mentoring 이 가진 것만 읽는다 — 사람(회원 읽기 모델), 멘토 설정, 응답 지표.
 * 성적 자격·화풍별 성적·대표작·「내가 뽑은 횟수」는 Evaluation 몫이라 {@code MentorEvaluation} 으로 받는다(6단계 정책 2).
 *
 * <p><b>N+1 을 피한다.</b> 목록 한 장에 멘토가 수십 명이고 카드마다 응답 지표가 붙는다. 멘토마다 질의를 돌리지 않고 한 번에 센다.
 */
public interface MentorQuery {

	/**
	 * 멘토 카드의 뼈대. 활동 중이고, 보는 사람이 아니고, 멘토를 끄지 않은 사람만.
	 *
	 * <p><b>「멘토로 등록한 사람」이 아니라 「자격이 있는 사람」을 뽑는다.</b> 명세도 「신청하는 게 아니라 조건을 채우면 열린다」다.
	 * {@code is_mentor} 는 수동 부여로 남긴다 — 자격이 없어도 사람이 켜 둔 경우를 존중한다.
	 *
	 * @param qualifiedIds         성적으로 자격이 있는 사람(Evaluation 이 준다)
	 * @param includeManualMentors 수동 부여({@code is_mentor})도 넣는다. 화풍으로 거를 때는 넣지 않는다 — 그 화풍에 자격이 있는
	 *                             사람만 남아야 한다
	 */
	List<Card> cards(long viewerId, Collection<Long> qualifiedIds, boolean includeManualMentors);

	/**
	 * 프로필 한 사람. 조건은 {@link #cards} 와 같다(화풍으로 거르지 않는다).
	 *
	 * @param qualified 성적으로 자격이 있는가(Evaluation 이 준다)
	 */
	Optional<Card> card(long viewerId, long mentorId, boolean qualified);

	/** 공개에 동의한 지난 답변. 프로필에 미리보기로 붙는다 */
	List<AnswerPreview> archivedAnswers(long mentorId, int limit);

	/**
	 * @param price 멘토가 정한 단가. <b>표시용이다</b> — 실제로 잠기는 금액은 체인의 {@code MentoringEscrow.configs} 값이고 둘이
	 *              어긋날 수 있다
	 */
	record Card(
			long userId,
			String handle,
			String nickname,
			String profileImageKey,
			/** 예치를 걸 상대. 지갑을 안 연결했으면 null 이고 요청을 만들 수 없다 */
			String walletAddress,
			int price,
			int dailyLimit,
			long todayCount,
			long respondedCount,
			long ignoredCount,
			long answeredCount,
			Double responseHours
	) {

		/** 오늘 더 받을 수 있나. 넘겼으면 컨트랙트도 {@code MentorDailyCap} 으로 거절한다 */
		public boolean acceptingToday() {
			return todayCount < dailyLimit;
		}

		/** 분모에 살아 있는 요청은 안 넣는다. {@code MentoringQuery.Counters} 와 같은 규칙 */
		public double responseRate() {
			long total = respondedCount + ignoredCount;
			return total == 0 ? 1.0 : (double) respondedCount / total;
		}
	}

	record AnswerPreview(
			long threadId, String styleId, String question, String excerpt,
			Boolean helpful, java.time.Instant at) {
	}
}
