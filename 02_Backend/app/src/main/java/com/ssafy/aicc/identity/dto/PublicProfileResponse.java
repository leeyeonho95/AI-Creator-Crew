package com.ssafy.aicc.identity.dto;

import java.time.Instant;
import java.util.List;

import com.ssafy.aicc.identity.service.PublicProfileView;

/**
 * 프론트 `PublicProfileSchema` 그대로다. 칸 이름을 바꾸거나 빠뜨리면 zod 가 <b>응답 전체를</b>
 * 버린다 — 이 스키마에는 `.optional()` 이 하나도 없다.
 */
public record PublicProfileResponse(
		String handle,
		String nickname,
		String profileImage,
		String headline,
		List<StyleStanding> standings,
		List<BestWork> bestWorks,
		Activity activity,
		Mentor mentor,
		Verify verify
) {

	/** 내 프로필과 같은 모양이다. 화면이 같은 컴포넌트로 그린다 */
	public record StyleStanding(
			String styleId, String tier, long score, Long rank, long total, Integer delta, long works) {
	}

	public record BestWork(String workId, String title, String thumbUrl, String styleId, long rating) {
	}

	public record Activity(long matches, long works, Instant joinedAt) {
	}

	public record Mentor(int price) {
	}

	public record Verify(String styleSlug, int seasonNo) {
	}

	public static PublicProfileResponse from(PublicProfileView view) {
		return new PublicProfileResponse(
				view.handle(),
				view.nickname(),
				view.profileImage(),
				view.headline(),
				view.standings().stream()
						.map(standing -> new StyleStanding(
								standing.styleId(), standing.tier(), standing.score(),
								standing.rank(), standing.total(), standing.delta(), standing.works()))
						.toList(),
				view.bestWorks().stream()
						.map(work -> new BestWork(
								work.workId(), work.title(), work.thumbUrl(), work.styleId(),
								work.rating()))
						.toList(),
				new Activity(
						view.activity().matches(),
						view.activity().works(),
						view.activity().joinedAt()),
				view.mentor() == null ? null : new Mentor(view.mentor().price()),
				view.verify() == null ? null
						: new Verify(view.verify().styleSlug(), view.verify().seasonNo()));
	}
}
