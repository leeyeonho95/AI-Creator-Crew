package com.ssafy.aicc.mentoring.service;

import java.util.List;
import java.util.Optional;

/**
 * 멘토 찾기·프로필이 쓰는 읽기 전용 질의(SC-18 · SC-19).
 *
 * <p><b>N+1 을 피하려고 셋으로 나눈다.</b> 목록 한 장에 멘토가 수십 명이고 카드마다
 * 성적·응답 지표·대표작이 붙는다. 멘토마다 질의를 돌리면 화면 한 번에 수백 번이 나간다.
 *
 * <pre>
 *   cards()     사람과 응답 지표와 「내가 뽑은 횟수」를 한 번에
 *   standings() 그 사람들의 화풍별 성적을 한 번에
 *   topWorks()  그 사람들의 대표작을 한 번에
 * </pre>
 */
public interface MentorQuery {

	/**
	 * 멘토 카드의 뼈대.
	 *
	 * @param viewerId   보는 사람. 「내가 뽑은 횟수」가 사람마다 다르다
	 * @param styleTagId 화풍으로 거를 때. null 이면 전부
	 */
	List<Card> cards(long viewerId, Long styleTagId);

	Optional<Card> card(long viewerId, long mentorId);

	/** 화풍별 성적. 자격(상위 3작)이 있는 것만 돌아온다. 창작자 랭킹과 같은 규칙(RTG-05) */
	List<Standing> standings(List<Long> mentorIds);

	/** 대표작. 레이팅 높은 순, 공개 작품만 */
	List<Work> topWorks(List<Long> mentorIds, int perMentor);

	/** 공개에 동의한 지난 답변. 프로필에 미리보기로 붙는다 */
	List<AnswerPreview> archivedAnswers(long mentorId, int limit);

	/**
	 * @param price      멘토가 정한 단가. <b>표시용이다</b> — 실제로 잠기는 금액은 체인의
	 *                   {@code MentoringEscrow.configs} 값이고 둘이 어긋날 수 있다
	 * @param pickedByMe 보는 사람이 투표에서 이 창작자의 작품을 고른 횟수. 추천 근거다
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
			Double responseHours,
			long pickedByMe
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

	/** @param scoreMilli 상위 3작 평균. 1/1000 단위 */
	record Standing(long mentorId, String styleId, long scoreMilli, long works) {
	}

	record Work(long mentorId, long artworkId, String title, String objectKey, String styleId, long ratingMilli) {
	}

	record AnswerPreview(
			long threadId, String styleId, String question, String excerpt,
			Boolean helpful, java.time.Instant at) {
	}
}
