package com.ssafy.aicc.report.dto;

import java.time.Instant;
import java.util.List;

/** 작품 성적 리포트(프론트 {@code WorkReportSchema}). SC-14 · 문서 §6.7 */
public record WorkReportResponse(
		String workId,
		String thumbUrl,
		String styleId,
		/** 측정 중(10경기 미만)이면 null. {@code RatingDisclosure} 규칙이다 */
		Integer rating,
		long matchCount,

		/** 20경기를 채웠는가. false 면 아래 분석 항목이 전부 비어 있다 */
		boolean analyzed,
		/** 분석까지 남은 경기 수 */
		long matchesNeeded,
		/** 20~49경기. 화면이 「표본이 적어 참고용」을 붙인다 */
		boolean lowSample,

		long wins,
		long losses,
		/** 레이팅 추이. {@code at} 은 <b>그 경기를 치른 시각</b>이다 — 가로축이 시간이다 */
		List<TrendPoint> trend,

		CloseLosses closeLosses,
		/** 패율 구간이 평균보다 <b>확실히 위</b>인 해시태그 */
		List<Pattern> weaknesses,
		/** 확실히 아래인 해시태그. 패배만 나열하지 않는다 */
		List<Pattern> strengths,

		List<Opponent> beat,
		List<Opponent> lostTo,
		List<Nemesis> nemeses,
		Bands bands,
		List<HeadToHead> head2head
) {

	public record TrendPoint(Instant at, int rating) {
	}

	/** 숨긴 상대는 {@code thumbUrl} 이 null 이다. 전적은 남긴다 */
	public record Opponent(String workId, String thumbUrl, String creatorHandle, String creatorNickname) {
	}

	/** @param lift (진 상대 중 이 태그 비율) ÷ (전체 상대 중 이 태그 비율). <b>크기를 말할 때만 쓴다</b> */
	public record Pattern(String tag, double lift, long wins, long losses) {
	}

	/** 레이팅 차 50 이내로 진 경기 */
	public record CloseLosses(long count, List<Opponent> opponents) {
	}

	public record Nemesis(
			String workId, String thumbUrl, String creatorHandle, String creatorNickname,
			long met, long lost) {
	}

	/** 패배를 상대 레이팅 구간으로 나눈 것 */
	public record Bands(long below, long near, long above) {
	}

	public record HeadToHead(
			String workId, String thumbUrl, String creatorHandle, String creatorNickname,
			long won, long lost) {
	}
}
