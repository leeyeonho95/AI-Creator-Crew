package com.ssafy.aicc.identity.service;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.rating.RatingTier;
import com.ssafy.aicc.identity.domain.User;

/**
 * 남에게 보이는 프로필 한 건(프론트 SC-25).
 *
 * <p><b>{@link MyProfileService} 와 나란히 app 에 둔다.</b> 사용자·작품·평가를 한 화면에
 * 모으는데 도메인 모듈끼리는 Gradle 의존이 막혀 있다.
 *
 * <p><b>공개를 꺼둔 사람은 「없음」으로 답한다.</b> 403 을 주면 「이 사람은 있는데 숨겼다」가
 * 새어 나간다 - 핸들을 하나씩 넣어보면 누가 가입했는지 알 수 있다. 404 면 없는 것과 숨긴
 * 것이 구분되지 않는다.
 */
@Service
public class PublicProfileService {

	/** 격자로 깔아 보는 자리다. 한 점씩 넘기는 내 프로필(6작)과 수는 같지만 고르는 기준이 다르다. */
	private static final int BEST_WORKS = 6;

	/** Rating 은 1/1000 단위로 저장된다. 화면은 점수 단위로 읽는다. */
	private static final long MILLI_PER_POINT = 1_000L;

	/**
	 * 백분율을 쓸 수 있는 조건.
	 *
	 * <p><b>「상위 75%」는 자랑이 아니다.</b> 4명 중 3등을 그렇게 쓰면 자랑처럼 읽히는데 사실은
	 * 아니다. 모수가 충분하고 실제로 위쪽일 때만 백분율을 쓰고, 아니면 티어를 적는다.
	 * 프론트 목(`fixtures.headlineOf`)과 <b>같은 값이어야 한다</b> - 다르면 목으로 본 문장과
	 * 실서버 문장이 갈린다.
	 */
	private static final long MIN_POOL = 10;
	private static final long TOP_CUT = 30;

	private static final Map<String, String> TIER_KO = Map.of(
			"BRONZE", "브론즈",
			"SILVER", "실버",
			"GOLD", "골드",
			"PLATINUM", "플래티넘",
			"DIAMOND", "다이아");

	private final MyProfileQuery profileQuery;
	private final ArtworkImageUrlResolver imageUrlResolver;

	public PublicProfileService(MyProfileQuery profileQuery, ArtworkImageUrlResolver imageUrlResolver) {
		this.profileQuery = profileQuery;
		this.imageUrlResolver = imageUrlResolver;
	}

	@Transactional(readOnly = true)
	public PublicProfileView get(long userId) {
		MyProfileQuery.Card card = profileQuery.card(userId);
		if (card == null || !card.publicProfile()) {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND, "사용자를 찾을 수 없습니다.");
		}

		List<MyProfileQuery.Standing> standings = profileQuery.standings(userId);
		MyProfileQuery.Activity activity = profileQuery.activity(userId);
		long matches = profileQuery.totalMatches(userId);

		List<MyProfileView.StyleStanding> shown = standings.stream()
				.map(PublicProfileService::toStanding)
				.toList();

		List<PublicProfileView.BestWork> best = profileQuery.bestWorks(userId, BEST_WORKS).stream()
				.map(work -> new PublicProfileView.BestWork(
						String.valueOf(work.artworkId()),
						work.title(),
						imageUrlResolver.resolve(work.objectKey()),
						work.styleId(),
						work.ratingMilli() / MILLI_PER_POINT))
				.toList();

		return new PublicProfileView(
				/* V17 백필을 거치지 않은 행이 남아 있어도 비지 않게 한다.
				   `MySettingsService`·`CurrentUserQueryService` 와 같은 대체값이다 - 다르면
				   화면 세 곳의 @핸들이 갈린다. 스키마가 문자열 필수라 null 이면 zod 가
				   응답 전체를 버린다 */
				card.handle() != null ? card.handle() : User.defaultHandle(userId),
				card.nickname(),
				// 저장된 것은 오브젝트 키다. 주소는 서명이 붙고 만료되므로 여기서 푼다
				card.profileImage() == null || card.profileImage().isBlank()
						? null : imageUrlResolver.resolve(card.profileImage()),
				headline(matches, standings.isEmpty() ? null : standings.getFirst(), activity.works()),
				shown,
				best,
				new PublicProfileView.Activity(matches, activity.works(), activity.joinedAt()),
				mentor(card),
				// 체인에서 읽어야 한다. 스키마가 nullable 이라 화면은 이 칸 없이도 선다.
				null);
	}

	/**
	 * 한 줄 실적.
	 *
	 * <p>자격 스타일이 하나도 없으면 순위를 말할 수 없다. 그때 「0위」나 빈 문장을 주면 화면이
	 * 무너지므로 <b>무엇이 없는지를 말한다.</b>
	 */
	private static String headline(long matches, MyProfileQuery.Standing best, long works) {
		if (best == null) {
			return "아직 순위에 오르지 않았습니다 · " + works + "작 출품";
		}

		String base = "%,d경기 블라인드 평가 기준 %s 스타일".formatted(matches, best.styleName());
		long percent = Math.max(1, Math.round(best.rank() * 100.0 / best.total()));

		if (best.total() >= MIN_POOL && percent <= TOP_CUT) {
			return base + " 상위 " + percent + "%";
		}
		String tier = RatingTier.ofMilli(best.scoreMilli()).name();
		return base + " " + TIER_KO.getOrDefault(tier, tier);
	}

	/** 멘토가 아니면 <b>객체째 null</b>이다. 단가를 안 정했으면 0 으로 내보낸다(스키마가 숫자다). */
	private static PublicProfileView.Mentor mentor(MyProfileQuery.Card card) {
		if (!card.mentor()) {
			return null;
		}
		return new PublicProfileView.Mentor(card.mentorPrice() == null ? 0 : card.mentorPrice());
	}

	private static MyProfileView.StyleStanding toStanding(MyProfileQuery.Standing standing) {
		return new MyProfileView.StyleStanding(
				standing.styleId(),
				RatingTier.ofMilli(standing.scoreMilli()).name(),
				standing.scoreMilli() / MILLI_PER_POINT,
				standing.rank(),
				standing.total(),
				// Snapshot 기능 전까지는 비교 대상이 없다. 내 프로필도 같다.
				null,
				standing.works());
	}
}
