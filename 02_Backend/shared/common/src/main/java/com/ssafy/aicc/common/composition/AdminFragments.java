package com.ssafy.aicc.common.composition;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 관리자 조회 조각(결정 #37, {@code docs/features/msa-composition-api.md} §3). 주인 서비스가 이 모양으로 주고 app 이 화면
 * 응답으로 조립한다.
 */
public final class AdminFragments {

	/** 통계를 한 번에 묻는 사람 수 상한. 관리자 목록 한 화면(50명)보다 크다 */
	public static final int MAX_IDS = 100;

	private AdminFragments() {
	}

	/**
	 * Identity 의 회원 한 줄.
	 *
	 * @param status 화면 상태. 계정이 정지면 SUSPENDED, 아니면 제재 단계, 기록이 없으면 NORMAL
	 * @param note   판정 근거. 제재 기록이 없으면 null
	 */
	public record AdminUser(long userId, String handle, String nickname, OffsetDateTime joinedAt, String status,
			String note) {
	}

	/** @param total 조건에 맞는 전체 수. {@code items} 는 {@code limit} 으로 자른 것이다 */
	public record AdminUserPage(List<AdminUser> items, long total) {
	}

	public record UserIds(List<Long> userIds) {
	}

	public record CreatorWorks(long userId, long works) {
	}

	public record CreatorWorksList(List<CreatorWorks> items) {
	}

	/**
	 * @param goldTotal     레이팅이 양쪽에 있는 골드 쌍 선택 수
	 * @param goldPassed    그중 현재 레이팅이 높은 쪽을 고른 수
	 * @param avgResponseMs 선택한 투표의 평균 응답 시간. 기록이 없으면 null
	 */
	public record VoterStats(long userId, long votes, long goldTotal, long goldPassed, Double avgResponseMs) {
	}

	public record VoterStatsList(List<VoterStats> items) {
	}

	/** @param uploads 기준 시각 뒤에 업로드를 마친 작품 수 */
	public record ArtworkOverview(long uploads, long reviewPending, long reviewAppeal) {
	}

	public record EvaluationOverview(long sessions) {
	}

	public record StudioOverview(long generates) {
	}

	/** Artwork 의 화풍 한 줄. {@code aiHit / aiTotal} 이 AI 분류 정확도다 */
	public record ArtworkStyleStat(long styleId, String displayName, boolean active, long works, long aiTotal,
			long aiHit) {
	}

	public record ArtworkStyleStats(List<ArtworkStyleStat> items) {
	}

	/** @param avgRatingMilli 평균 레이팅(1/1000 단위). 레이팅이 없으면 null */
	public record EvaluationStyleStat(long styleId, long matches, Double avgRatingMilli) {
	}

	public record EvaluationStyleStats(List<EvaluationStyleStat> items) {
	}
}
