package com.ssafy.aicc.common.composition;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 내 프로필·공개 프로필 조각(결정 #37, {@code docs/features/msa-composition-api.md} §5). 주인 서비스가 이 모양으로 주고 app 이
 * 화면 응답으로 조립한다.
 */
public final class ProfileFragments {

	/** 대표작 후보를 한 번에 묻는 수 상한 */
	public static final int MAX_WORKS = 24;

	private ProfileFragments() {
	}

	/**
	 * Identity 의 사람 한 명. 활동 중(ACTIVE)인 계정만 준다.
	 *
	 * @param handle 비어 있을 수 있다(옛 행). 화면이 기본 handle 로 채운다
	 */
	public record ProfileCard(String handle, String nickname, String profileImage, boolean publicProfile,
			boolean mentor, OffsetDateTime joinedAt) {
	}

	/**
	 * Evaluation 몫. 창작자 랭킹과 같은 읽기 모델·규칙으로 센다(20경기 이상, 상위 3작 평균, 숨긴 작품 포함·내린 작품 제외).
	 *
	 * @param comparedPairs  이 사람이 남의 작품을 비교한 횟수
	 * @param totalMatches   이 사람 작품들이 치른 경기 수(숨긴 작품 포함)
	 * @param best           공개 작품의 레이팅 높은 순 번호. 제목·썸네일은 Artwork 가 준다
	 * @param qualifiedByRecord 한 화풍에 자격 작품(20경기 이상)이 3개 이상 있다 — 멘토 자격 판정
	 */
	public record EvaluationProfile(long comparedPairs, long totalMatches, List<Standing> standings,
			List<RatedWork> best, boolean qualifiedByRecord) {
	}

	/** @param works 이 화풍의 내 작품 수(숨긴 작품 포함) */
	public record Standing(long styleId, long scoreMilli, long rank, long total, long works) {
	}

	public record RatedWork(long artworkId, long ratingMilli) {
	}

	/**
	 * Artwork 몫.
	 *
	 * @param works  활동 중(ACTIVE) 작품 수
	 * @param recent 공개(숨기지 않은) 작품 최신순
	 * @param picked 요청한 번호 중 지금 공개(ACTIVE·숨김 아님·대표 화풍 있음)인 작품. 순서는 요청 순서다
	 * @param styles 화풍 이름 전부(꺼진 화풍 포함)
	 */
	public record ArtworkProfile(long works, List<Work> recent, List<Work> picked, List<StyleName> styles) {
	}

	/** @param objectKey 썸네일 키(없으면 원본 키). 주소는 서명이 붙으므로 app 이 푼다 */
	public record Work(long artworkId, String title, String objectKey, long styleId) {
	}

	public record StyleName(long styleId, String displayName) {
	}
}
