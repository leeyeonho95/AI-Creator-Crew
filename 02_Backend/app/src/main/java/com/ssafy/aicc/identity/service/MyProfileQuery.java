package com.ssafy.aicc.identity.service;

import java.time.Instant;
import java.util.List;

/**
 * 프로필 화면이 쓰는 읽기 전용 질의.
 *
 * <p>포트로 빼는 이유는 이 화면이 <b>네 모듈의 표를 한 번에 읽기 때문</b>이다 —
 * `users`·`votes`·`artworks`·`artwork_ratings`. JPA 로 모으면 화면 한 번에 질의가
 * 여러 번 나가고, 그렇다고 도메인 모듈끼리 의존을 걸 수는 없다.
 * `MyArtworkQuery`·`StudioCreationQuery` 가 같은 이유로 같은 모양이다.
 */
public interface MyProfileQuery {

	Activity activity(long userId);

	List<RecentWork> recentWorks(long userId, int limit);

	/** 자격(상위 3작)이 있는 스타일만 돌아온다. 규칙은 창작자 랭킹과 같다(RTG-05). */
	List<Standing> standings(long userId);

	/**
	 * 사람 자체의 값. 내 프로필과 공개 프로필이 같이 쓴다.
	 *
	 * <p>{@code null} 이면 그런 사용자가 없거나 활동 상태가 아니다.
	 */
	Card card(long userId);

	/**
	 * 레이팅 높은 순으로 몇 작. 공개 프로필의 대표작이다.
	 *
	 * <p>내 프로필의 {@code recentWorks}(최근 올린 것)와 <b>고르는 기준이 다르다.</b>
	 * 남에게 보이는 자리는 포트폴리오라 잘된 것이 앞에 와야 하고, 내 자리는 방금 올린 것이
	 * 어떻게 됐는지 보는 곳이다.
	 */
	List<BestWork> bestWorks(long userId, int limit);

	/**
	 * 이 사람 작품들이 치른 경기 수 합계.
	 *
	 * <p>{@link Activity#comparedPairs()} 와 <b>다른 값이다</b> — 저쪽은 이 사람이 남을 비교한
	 * 횟수고 이쪽은 이 사람 작품이 평가받은 횟수다. 공개 프로필의 「총 경기」는 뒤쪽이다.
	 */
	long totalMatches(long userId);

	record Activity(long comparedPairs, long works, long mentoringsAsked, long mentoringsAnswered,
			Instant joinedAt) {
	}

	record RecentWork(long artworkId, String title, String objectKey, String styleId) {
	}

	/** @param ratingMilli 1/1000 단위. 화면은 점수 단위로 읽는다 */
	record BestWork(long artworkId, String title, String objectKey, String styleId, long ratingMilli) {
	}

	/**
	 * @param publicProfile 본인이 공개를 꺼두면 false. 공개 프로필은 이때 없는 것처럼 답한다
	 * @param mentorPrice   멘토가 아니거나 단가를 안 정했으면 null
	 */
	record Card(
			String handle,
			String nickname,
			String profileImage,
			boolean publicProfile,
			boolean mentor,
			Integer mentorPrice,
			Instant joinedAt
	) {
	}

	/**
	 * @param scoreMilli 상위 3작 `rating_milli` 평균. 0 방향 절단
	 * @param styleName  `tags.display_name`. 공개 프로필의 한 줄 요약을 <b>서버가 문장으로</b>
	 *                   만들기 때문에 이름이 필요하다 — 상위 몇 %인지는 전체 분포를 알아야 나오고,
	 *                   그 값과 이름이 한 문장에 같이 들어간다
	 */
	record Standing(String styleId, String styleName, long scoreMilli, long rank, long total, long works) {
	}
}
