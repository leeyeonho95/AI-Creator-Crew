package com.ssafy.aicc.identity.service;

import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;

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

	public MyProfileView get(long userId) {
		CurrentUserResult user = currentUserQueryService.findActiveUser(userId);
		MyProfileQuery.Profile profile = profileQuery.load(userId, RECENT_WORKS, 0, false);
		if (profile.card() == null) {
			// 인증을 통과했으므로 활동 중이어야 한다. 그 사이에 정지·탈퇴됐으면 빈 값을 주지 않는다 — 0 으로 그리면 사실을 감춘다
			throw new IllegalStateException("사용자를 찾을 수 없습니다: " + userId);
		}
		MyProfileQuery.Activity activity = profile.activity();
		MyProfileQuery.Card card = profile.card();

		List<MyProfileView.StyleStanding> standings = profile.standings().stream()
				.map(MyProfileService::toStanding)
				.toList();

		List<MyProfileView.RecentWork> recentWorks = profile.recentWorks().stream()
				.map(work -> new MyProfileView.RecentWork(
						String.valueOf(work.artworkId()),
						work.title(),
						imageUrlResolver.resolve(work.objectKey()),
						work.styleId()))
				.toList();

		return new MyProfileView(
				user.handle(),
				user.nickname(),
				/* ⚠ **null 로 박아두면 안 된다.** 「users 에 컬럼이 없다」고 적혀 있었는데
				   사실이 아니다 - V16 이 `profile_image` 를 더했고 내 정보 화면은 그걸 읽고
				   있었다. 그래서 설정에서 사진을 바꿔도 내 프로필의 동그라미는 영영 비어
				   있었다. 값이 없는 것과 안 읽는 것은 다르다 */
				// 저장된 것은 오브젝트 키다. 주소는 서명이 붙고 만료되므로 여기서 푼다
				card == null ? null : imageUrlOf(card.profileImage()),
				topTier(standings),
				balanceReader.balanceOf(user),
				standings,
				new MyProfileView.Activity(
						activity.comparedPairs(),
						activity.works(),
						activity.mentoringsAsked(),
						activity.mentoringsAnswered(),
						activity.joinedAt()),
				recentWorks);
	}

	private String imageUrlOf(String objectKey) {
		return objectKey == null || objectKey.isBlank() ? null : imageUrlResolver.resolve(objectKey);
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
