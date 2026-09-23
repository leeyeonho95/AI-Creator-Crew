package com.ssafy.aicc.evaluation.application;

/**
 * 창작자 랭킹 한 줄(api.md 3.3).
 *
 * @param score        상위 3작 Rating 평균을 점수 단위로 절단한 값
 * @param countedWorks 평균에 들어간 작품 수. 현재 규칙에서는 항상 3이다
 * @param topWorkId    대표 작품. 자격 작품 중 공개 상태인 최고 점수 작품이며 없으면 null이다
 * @param topThumbUrl  {@code topWorkId}의 Presigned GET URL. 없으면 null이다
 */
public record RankedCreator(
		long rank,
		long creatorId,
		String nickname,
		boolean isMentor,
		/** 프로필 사진 주소. 안 올린 사람은 null 이고 화면이 닉네임 첫 글자로 떨어진다 */
		String profileImage,
		int score,
		String tier,
		int countedWorks,
		Long topWorkId,
		String topThumbUrl
) {
}
