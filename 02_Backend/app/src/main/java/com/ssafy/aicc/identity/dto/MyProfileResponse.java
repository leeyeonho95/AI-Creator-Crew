package com.ssafy.aicc.identity.dto;

import java.time.Instant;
import java.util.List;

import com.ssafy.aicc.identity.service.MyProfileView;

/**
 * 프론트 `MyProfileSchema` 그대로다. 칸 이름을 바꾸거나 빠뜨리면 zod 가 <b>응답 전체를</b> 버린다 —
 * 대부분의 칸이 `.optional()` 이 아니다.
 */
public record MyProfileResponse(
		String handle,
		String nickname,
		String profileImage,
		String topTier,
		long tokenBalance,
		List<StyleStanding> standings,
		Activity activity,
		List<RecentWork> recentWorks
) {

	public record StyleStanding(
			String styleId, String tier, long score, Long rank, long total, Integer delta, long works) {
	}

	public record Activity(long comparedPairs, long works, long mentorings, Instant joinedAt) {
	}

	public record RecentWork(String workId, String thumbUrl, String styleId) {
	}

	public static MyProfileResponse from(MyProfileView view) {
		return new MyProfileResponse(
				view.handle(),
				view.nickname(),
				view.profileImage(),
				view.topTier(),
				view.tokenBalance(),
				view.standings().stream()
						.map(standing -> new StyleStanding(
								standing.styleId(), standing.tier(), standing.score(),
								standing.rank(), standing.total(), standing.delta(), standing.works()))
						.toList(),
				new Activity(
						view.activity().comparedPairs(),
						view.activity().works(),
						view.activity().mentorings(),
						view.activity().joinedAt()),
				view.recentWorks().stream()
						.map(work -> new RecentWork(work.workId(), work.thumbUrl(), work.styleId()))
						.toList());
	}
}
