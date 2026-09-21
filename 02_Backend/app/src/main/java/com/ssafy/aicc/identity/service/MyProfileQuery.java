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

	record Activity(long comparedPairs, long works, Instant joinedAt) {
	}

	record RecentWork(long artworkId, String objectKey, String styleId) {
	}

	/** @param scoreMilli 상위 3작 `rating_milli` 평균. 0 방향 절단 */
	record Standing(String styleId, long scoreMilli, long rank, long total, long works) {
	}
}
