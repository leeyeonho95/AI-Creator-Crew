package com.ssafy.aicc.evaluation.application;

/**
 * 월별 창작자 랭킹 한 줄.
 *
 * <p>작품 쪽({@link RankedMonthlyWork})은 {@code rating}인데 여기는 {@code score}다. 이름이 다른
 * 것은 값이 다르기 때문이다 — 작품은 Elo 레이팅 그 자체고, 창작자는 상위 3작 평균이라 Elo가
 * 아니다. 누적 창작자 랭킹도 {@code score}를 쓴다.
 *
 * @param score   상위 3작 평균을 점수 단위로 절단한 값. 모자란 자리는 초기 레이팅으로 채운다
 * @param works   그 달 20경기를 채운 작품 수. 평균에 들어간 수가 아니라 자격을 채운 수다
 * @param votes   그 사람 작품들이 그 달에 받은 표의 합
 * @param matches 그 사람 작품들이 그 달에 치른 경기의 합
 * @param topWorkId   대표 작품. 자격 작품 중 공개 상태인 최고 레이팅 작품이며 없으면 null이다
 * @param topThumbUrl {@code topWorkId}의 Presigned GET URL. 없으면 null이다
 */
public record RankedMonthlyCreator(
		long rank,
		long creatorId,
		String nickname,
		boolean isMentor,
		/** 프로필 사진 주소. 안 올렸으면 null 이고 화면이 닉네임 첫 글자로 떨어진다 */
		String profileImage,
		int score,
		long votes,
		long matches,
		int works,
		Long topWorkId,
		String topThumbUrl
) {
}
