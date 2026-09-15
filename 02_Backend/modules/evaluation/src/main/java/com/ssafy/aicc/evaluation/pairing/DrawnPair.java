package com.ssafy.aicc.evaluation.pairing;

/**
 * 추첨 결과 한 쌍. 좌우는 이미 무작위로 정해진 상태다(VOT-06).
 *
 * @param leftArtworkId  화면 왼쪽(a)
 * @param rightArtworkId 화면 오른쪽(b)
 * @param goldStandard   골드 스탠다드 조건(양측 경기 수·격차)을 만족해 배치된 쌍인지
 * @param band           실제 점수차 구간. 템플릿 구간과 다를 수 있다(후보 부족으로 넓힌 경우)
 * @param position       세션 내 0 기반 위치
 */
public record DrawnPair(long leftArtworkId, long rightArtworkId, boolean goldStandard, GapBand band, int position) {

	public DrawnPair {
		if (leftArtworkId == rightArtworkId) {
			throw new IllegalArgumentException("a pair must contain two different artworks");
		}
		if (band == null) {
			throw new IllegalArgumentException("band must not be null");
		}
		if (position < 0) {
			throw new IllegalArgumentException("position must not be negative");
		}
	}

	public boolean contains(long artworkId) {
		return leftArtworkId == artworkId || rightArtworkId == artworkId;
	}
}
