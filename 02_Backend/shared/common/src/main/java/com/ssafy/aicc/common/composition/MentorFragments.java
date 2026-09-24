package com.ssafy.aicc.common.composition;

import java.util.List;

/**
 * 멘토링 조각(6단계 정책 2). 두 방향이 있다.
 *
 * <ul>
 *   <li>Evaluation → Mentoring: 멘토 찾기·프로필의 성적·대표작·「내가 뽑은 횟수」·배지</li>
 *   <li>Mentoring → app: 내 프로필·내 설정의 멘토링 몫(요청 수·답변 수·멘토 설정)</li>
 * </ul>
 */
public final class MentorFragments {

	/** 한 번에 묻는 창작자 수 상한 */
	public static final int MAX_BATCH = 500;
	/** 창작자 한 명에게 싣는 대표작 상한. 프로필이 6장이다 */
	public static final int MAX_WORKS = 12;
	/** 멘토 자격을 볼 때 거슬러 보는 시즌 수 */
	public static final int BADGE_WINDOW = 12;
	/** 그 안에서 필요한 배지 수 */
	public static final int BADGE_REQUIRED = 3;

	private MentorFragments() {
	}

	/** 성적으로 멘토 자격이 있는 창작자(한 화풍에 20경기 이상 작품 3개). 수동 부여·멘토 끄기는 Mentoring 이 본다 */
	public record Candidates(List<Long> creatorIds) {
	}

	/**
	 * @param styleTagId 「내가 뽑은 횟수」를 그 화풍으로 좁힌다. null 이면 전부
	 * @param perCreator 창작자마다 실을 대표작 수. 0 이면 싣지 않는다
	 * @param badges     배지 수를 센다. 한 화풍에 월별 랭킹을 {@value #BADGE_WINDOW} 번 읽으므로 프로필 한 사람에만 켠다
	 */
	public record DetailsRequest(List<Long> creatorIds, Long viewerId, Long styleTagId, int perCreator,
			boolean badges) {
	}

	/** 물은 순서대로 한 번씩. 성적이 없는 창작자도 빈 목록으로 싣는다 */
	public record Details(List<CreatorDetail> items) {
	}

	/** @param pickedByMe 보는 사람이 투표에서 이 창작자의 작품을 고른 횟수. 추천 근거다 */
	public record CreatorDetail(long creatorId, long pickedByMe, List<Standing> standings, List<Work> works) {
	}

	/**
	 * 화풍별 성적. 창작자 랭킹과 같은 규칙이다.
	 *
	 * @param scoreMilli 상위 3작 평균. 1/1000 단위
	 * @param tier       {@code RatingTier} 이름
	 * @param badges     최근 {@value #BADGE_WINDOW} 시즌 배지 수. 세지 않았으면 null
	 */
	public record Standing(String styleId, long scoreMilli, long works, String tier, Long badges) {
	}

	/** @param objectKey 썸네일(없으면 원본) 오브젝트 키. 주소 서명은 보여주는 쪽이 한다 */
	public record Work(long artworkId, String title, String objectKey, String styleId, long ratingMilli) {
	}

	/**
	 * 내 프로필·내 설정의 멘토링 몫. 설정 칸은 저장된 값 그대로다 — 안 정했으면 null 이고 기본값은 화면 쪽이 채운다.
	 *
	 * @param asked    내가 보낸 요청 수
	 * @param answered 내가 답한 요청 수
	 */
	public record MentoringProfile(long asked, long answered, Integer price, Integer dailyLimit, boolean optedOut) {
	}

	/** 보낸 칸만 바꾼다. null 인 칸은 그대로 둔다 */
	public record SettingsPatch(Integer price, Integer dailyLimit, Boolean optedOut) {
	}
}
