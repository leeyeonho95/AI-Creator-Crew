package com.ssafy.aicc.evaluation.application;

/**
 * 월별 작품 랭킹 한 줄.
 *
 * <p>누적 랭킹({@link RankedWork})과 모양이 비슷하지만 <b>세는 값이 다르다.</b> 여기 `rating`은 그 달
 * 경기만으로 1000부터 다시 계산한 값이고, 누적은 평생 기록이다. 같은 작품이라도 두 숫자가 다르다.
 *
 * <p>`votes`·`matches`는 <b>보조 지표</b>다. 화면에 「25표 / 30전」으로 같이 보여주기 위한 것이고
 * 정렬에는 쓰지 않는다.
 *
 * @param rank   정렬 위치. 1부터 시작한다
 * @param rating 그 달 레이팅. 공개용 정수이며 정렬은 milli 원값으로 한 뒤 여기서 나눈다
 * @param votes  그 달에 선택된 횟수
 * @param matches 그 달 경기 수. 20 이상만 여기 들어온다
 */
public record RankedMonthlyWork(
		long rank,
		long artworkId,
		/** 작품 이름. 없으면 화면이 번호로 떨어진다 */
		String title,
		String thumbUrl,
		int width,
		int height,
		int rating,
		long votes,
		long matches,
		long creatorId,
		String creatorNickname,
		boolean creatorIsMentor
) {
}
