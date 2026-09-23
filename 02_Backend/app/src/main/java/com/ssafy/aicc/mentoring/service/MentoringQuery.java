package com.ssafy.aicc.mentoring.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 멘토링 화면이 쓰는 읽기 전용 질의.
 *
 * <p>포트로 빼는 이유는 화면 한 번에 <b>네 표를 같이 읽기 때문</b>이다 —
 * {@code mentoring_threads}·{@code users}·{@code tags}·{@code artworks}. JPA 연관으로 묶으면
 * 목록 한 번에 질의가 여러 번 나가고, 도메인 모듈끼리 의존을 걸 수도 없다
 * ({@code MyProfileQuery} 와 같은 모양).
 */
public interface MentoringQuery {

	/** 받은 요청함(SC-21). 최신순 */
	List<Row> inbox(long mentorId);

	/** 내가 보낸 요청. 최신순 */
	List<Row> mine(long askerId);

	/** 대화 한 건(SC-22). 남의 것이면 비어 있다 */
	Optional<Detail> thread(long threadId, long viewerId);

	/** 멘토가 오늘 받은 수와 하루 한도. 한도를 안 정했으면 기본값이다 */
	Counters counters(long mentorId);

	/**
	 * 목록 한 줄.
	 *
	 * @param objectKey 붙인 작품의 썸네일 키. 안 붙였으면 null
	 */
	record Row(
			long threadId,
			String status,
			long askerId,
			String askerHandle,
			String askerNickname,
			long mentorId,
			String mentorHandle,
			String mentorNickname,
			String styleId,
			String question,
			Long artworkId,
			String objectKey,
			int price,
			Instant askedAt,
			Instant expiresAt,
			/** 컨트랙트가 발급한 예치 번호. 멘토의 거절 서명에 쓴다 */
			String escrowRequestId
	) {
	}

	/** 대화 화면. 목록에 없는 것(답변 본문·평가·작품 크기)이 더 붙는다 */
	record Detail(
			Row row,
			String answerText,
			Instant answeredAt,
			Boolean helpful,
			boolean archived,
			Integer artworkWidth,
			Integer artworkHeight
	) {
	}

	/**
	 * @param respondedCount 수락·답변·거절. <b>거절도 응답이다</b> — 거절을 미응답으로 세면
	 *                       멘토가 거절 대신 방치하게 되고, 방치가 요청자에게 더 나쁘다
	 * @param ignoredCount   기한을 넘겨 자동 반환된 건. 이것만 미응답이다
	 * @param answeredCount  실제로 답을 쓴 건
	 * @param responseHours  응답까지 걸린 평균 시간. 응답한 적이 없으면 null
	 */
	record Counters(
			long todayCount,
			int dailyLimit,
			long respondedCount,
			long ignoredCount,
			long answeredCount,
			Double responseHours
	) {

		/**
		 * 0~1. 분모에 <b>아직 살아 있는 요청은 넣지 않는다</b> — 방금 들어온 건 때문에 응답률이
		 * 떨어지면, 요청을 받을수록 지표가 나빠진다.
		 */
		public double responseRate() {
			long total = respondedCount + ignoredCount;
			return total == 0 ? 1.0 : (double) respondedCount / total;
		}
	}
}
