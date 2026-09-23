package com.ssafy.aicc.identity.service;

import java.time.Instant;
import java.util.List;

/**
 * 남에게 보이는 프로필(프론트 SC-25 `PublicProfileSchema`).
 *
 * <p><b>내 프로필과 고르는 값이 다르다.</b> 저쪽은 내가 방금 올린 것이 어떻게 됐는지 보는
 * 자리라 최근 작품과 토큰 잔액이 있고, 이쪽은 발주자나 채용 담당이 보는 포트폴리오라
 * 레이팅 상위 작품과 <b>문장으로 된 실적</b>이 있다. 잔액은 남에게 안 보인다.
 *
 * @param headline  「1,240경기 블라인드 평가 기준 일러스트 스타일 상위 12%」 같은 한 줄.
 *                  <b>숫자가 아니라 문장이다</b> - 「레이팅 1840」은 처음 보는 사람에게 아무
 *                  의미가 없다. 상위 몇 %인지는 전체 분포를 알아야 나오므로 서버가 만든다
 * @param mentor    멘토 자격이 있을 때만. 없으면 <b>객체째 null</b>이라 화면에서 칸이 사라진다
 * @param verify    이 숫자가 조작이 아님을 확인할 시즌. 체인에서 읽어야 해서 <b>아직 늘 null</b>이다
 */
public record PublicProfileView(
		String handle,
		String nickname,
		String profileImage,
		String headline,
		List<MyProfileView.StyleStanding> standings,
		List<BestWork> bestWorks,
		Activity activity,
		Mentor mentor,
		Verify verify
) {

	/** @param rating 점수 단위. 1/1000 단위 저장값을 절단한 값이다 */
	public record BestWork(String workId, String title, String thumbUrl, String styleId, long rating) {
	}

	/**
	 * @param matches 이 사람 <b>작품이 평가받은</b> 횟수다. 내 프로필의 「비교한 쌍」(이 사람이
	 *                남을 평가한 횟수)과 다른 값이므로 화면 문구도 「총 경기」로 다르다
	 */
	public record Activity(long matches, long works, Instant joinedAt) {
	}

	public record Mentor(int price) {
	}

	public record Verify(String styleSlug, int seasonNo) {
	}
}
