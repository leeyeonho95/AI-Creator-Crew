package com.ssafy.aicc.evaluation.application;

/**
 * 월별 레이팅을 다시 계산할 때 쓰는 경기 한 건.
 *
 * <p>`votes` 한 행에서 필요한 것만 뽑은 모양이다. 순서가 결과를 바꾸므로 읽어온 순서를 그대로
 * 유지해야 한다 — `voted_at ASC, id ASC`다(랭킹_기준.md §12).
 *
 * <p>`SKIPPED`는 여기 들어오지 않는다. 선택이 없으므로 경기가 아니고, 넣으면 경기 수가 부풀어
 * K 계수가 일찍 떨어진다.
 *
 * @param artworkAId        왼쪽 작품
 * @param artworkBId        오른쪽 작품
 * @param selectedArtworkId 선택된 쪽. 반드시 A 나 B 중 하나다
 */
public record MonthlyMatch(long artworkAId, long artworkBId, long selectedArtworkId) {

	public MonthlyMatch {
		if (artworkAId == artworkBId) {
			throw new IllegalArgumentException("artworkAId and artworkBId must differ");
		}
		if (selectedArtworkId != artworkAId && selectedArtworkId != artworkBId) {
			throw new IllegalArgumentException("selectedArtworkId must be artworkAId or artworkBId");
		}
	}

	/** 선택되지 않은 쪽. */
	public long loserArtworkId() {
		return selectedArtworkId == artworkAId ? artworkBId : artworkAId;
	}
}
