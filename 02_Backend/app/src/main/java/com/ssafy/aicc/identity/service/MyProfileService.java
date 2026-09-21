package com.ssafy.aicc.identity.service;

import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.evaluation.rating.RatingTier;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;

/**
 * 내 프로필 한 건(프론트 SC-24).
 *
 * <p><b>여러 모듈을 조립하므로 modules 가 아니라 app 에 둔다.</b> 사용자·작품·평가·체인을
 * 한 화면에 모으는데, 도메인 모듈끼리는 Gradle 의존이 막혀 있다.
 * {@code WalletLinkOrchestrationService} 가 같은 이유로 같은 자리에 있다.
 */
@Service
public class MyProfileService {


	/** 한 점씩 넘겨 보는 자리라 많이 필요하지 않다. 격자인 공개 프로필과 다르다. */
	private static final int RECENT_WORKS = 6;

	/** Rating 은 1/1000 단위로 저장된다. 화면은 점수 단위로 읽는다. */
	private static final long MILLI_PER_POINT = 1_000L;


	private final CurrentUserQueryService currentUserQueryService;
	private final MyProfileQuery profileQuery;
	private final ArtworkImageUrlResolver imageUrlResolver;
	private final TokenBalanceReader balanceReader;

	public MyProfileService(
			CurrentUserQueryService currentUserQueryService,
			MyProfileQuery profileQuery,
			ArtworkImageUrlResolver imageUrlResolver,
			TokenBalanceReader balanceReader
	) {
		this.currentUserQueryService = currentUserQueryService;
		this.profileQuery = profileQuery;
		this.imageUrlResolver = imageUrlResolver;
		this.balanceReader = balanceReader;
	}

	@Transactional(readOnly = true)
	public MyProfileView get(long userId) {
		CurrentUserResult user = currentUserQueryService.findActiveUser(userId);
		MyProfileQuery.Activity activity = profileQuery.activity(userId);

		List<MyProfileView.StyleStanding> standings = profileQuery.standings(userId).stream()
				.map(MyProfileService::toStanding)
				.toList();

		List<MyProfileView.RecentWork> recentWorks = profileQuery.recentWorks(userId, RECENT_WORKS).stream()
				.map(work -> new MyProfileView.RecentWork(
						String.valueOf(work.artworkId()),
						imageUrlResolver.resolve(work.objectKey()),
						work.styleId()))
				.toList();

		return new MyProfileView(
				handleOf(userId),
				user.nickname(),
				// users 에 컬럼이 없다. 스키마가 nullable 이라 null 이 정상이다.
				null,
				topTier(standings),
				balanceReader.balanceOf(user),
				standings,
				new MyProfileView.Activity(
						activity.comparedPairs(),
						activity.works(),
						// 멘토링 테이블이 없다. 화면이 칸을 요구하므로 0 으로 채운다.
						0L,
						activity.joinedAt()),
				recentWorks);
	}

	/**
	 * `users` 에 handle 컬럼이 없다.
	 *
	 * <p>명세의 `handle` 은 <b>자체 가입의 로그인 아이디</b>이고(`POST /api/auth/signup` 본문)
	 * 그 가입 흐름 자체가 미확정이라 채울 값이 없다. 닉네임을 쓰면 한글·공백이 섞여
	 * {@code /u/:handle} 주소가 지저분해지고, 닉네임을 바꾸는 순간 링크가 깨진다.
	 *
	 * <p>그래서 URL 에 안전하고 바뀌지 않는 id 로 만든다. 나중에 컬럼이 생기면
	 * <b>값만 바뀌고 응답 모양은 그대로다</b> — 프론트 계약이 안 깨진다.
	 */
	private static String handleOf(long userId) {
		return "u" + userId;
	}

	private static MyProfileView.StyleStanding toStanding(MyProfileQuery.Standing standing) {
		long score = standing.scoreMilli() / MILLI_PER_POINT;
		return new MyProfileView.StyleStanding(
				standing.styleId(),
				RatingTier.ofMilli(standing.scoreMilli()).name(),
				score,
				standing.rank(),
				standing.total(),
				// Snapshot 기능(커밋 8) 전까지는 비교 대상이 없다. MyRanking 도 같다.
				null,
				standing.works());
	}

	/** 가장 높은 티어. 자격 스타일이 하나도 없으면 null 이다. */
	private static String topTier(List<MyProfileView.StyleStanding> standings) {
		return standings.stream()
				.max(Comparator.comparingLong(MyProfileView.StyleStanding::score))
				.map(MyProfileView.StyleStanding::tier)
				.orElse(null);
	}

}
