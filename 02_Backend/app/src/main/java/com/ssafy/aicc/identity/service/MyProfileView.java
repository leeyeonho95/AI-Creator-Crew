package com.ssafy.aicc.identity.service;

import java.time.Instant;
import java.util.List;

/**
 * 내 프로필 한 건(프론트 `MyProfileSchema`).
 *
 * @param handle     `users.handle` (V17). 자체 가입은 사용자가 고른 아이디이고,
 *                   OAuth 가입은 {@code "u" + id} 다. 둘 다 URL 에 안전하고 닉네임과 달리
 *                   바뀌지 않으므로 {@code /u/:handle} 링크가 안 깨진다
 * @param topTier    {@code standings} 중 가장 높은 티어. 자격 스타일이 없으면 null
 * @param standings  자격이 있는 스타일만 담는다. 하나도 없으면 빈 목록
 */
public record MyProfileView(
		String handle,
		String nickname,
		String profileImage,
		String topTier,
		/** 온체인 잔액. <b>모르면 null</b> — 지갑 미연결·조회 실패는 0 이 아니다 */
		Long tokenBalance,
		List<StyleStanding> standings,
		Activity activity,
		List<RecentWork> recentWorks
) {

	/**
	 * @param score 상위 3작 Rating 평균. 점수 단위다(1/1000 이 아니다)
	 * @param rank  그 스타일 창작자 중 순위. 1부터
	 * @param delta 직전 Snapshot 대비. Snapshot 기능 전까지 항상 null
	 */
	public record StyleStanding(
			String styleId, String tier, long score, Long rank, long total, Integer delta, long works) {
	}

	/**
	 * @param mentorings 멘토링 테이블이 없어 <b>0 고정</b>이다. 화면이 칸을 요구하므로 채운다
	 */
	public record Activity(long comparedPairs, long works, long mentoringsAsked,
			long mentoringsAnswered, Instant joinedAt) {
	}

	public record RecentWork(String workId, String title, String thumbUrl, String styleId) {
	}
}
