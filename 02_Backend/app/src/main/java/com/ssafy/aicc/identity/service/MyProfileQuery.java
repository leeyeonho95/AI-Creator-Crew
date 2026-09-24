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

	/**
	 * 한 화면에 필요한 것을 한 번에 모은다 — 조각을 주인 서비스에서 받을 때(결정 #37) 같은 조각을 여러 번 부르지 않게.
	 *
	 * <p>{@code card} 가 {@code null} 이면(없거나 활동 중이 아닌 사람) 나머지는 비어 있다. {@code publicOnly} 인데 공개를 꺼 둔
	 * 사람이면 카드만 채우고 나머지 조각은 부르지 않는다 — 다른 조각이 죽어 있어도 404 로 답하게.
	 *
	 * @param recentWorks 최근 올린 공개 작품 수(내 프로필). 0 이면 싣지 않는다
	 * @param bestWorks   레이팅 높은 공개 작품 수(공개 프로필). 0 이면 싣지 않는다
	 * @param publicOnly  공개 프로필 요청이다
	 */
	Profile load(long userId, int recentWorks, int bestWorks, boolean publicOnly);

	/**
	 * @param standings    자격(상위 3작)이 있는 스타일만. 규칙은 창작자 랭킹과 같다(RTG-05)
	 * @param recentWorks  최근 올린 것. 내 자리는 방금 올린 것이 어떻게 됐는지 보는 곳이다
	 * @param bestWorks    레이팅 높은 순. 남에게 보이는 자리는 포트폴리오라 잘된 것이 앞에 와야 한다
	 * @param totalMatches 이 사람 작품들이 치른 경기 수 합계. {@link Activity#comparedPairs()} 와 <b>다른 값이다</b> —
	 *                     저쪽은 이 사람이 남을 비교한 횟수고 이쪽은 이 사람 작품이 평가받은 횟수다
	 */
	record Profile(Card card, Activity activity, List<Standing> standings, List<RecentWork> recentWorks,
			List<BestWork> bestWorks, long totalMatches) {
	}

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
