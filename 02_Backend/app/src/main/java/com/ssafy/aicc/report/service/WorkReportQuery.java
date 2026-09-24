package com.ssafy.aicc.report.service;

import java.util.Map;
import java.util.Set;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 작품 성적 리포트가 쓰는 읽기 전용 질의(SC-14 · 문서 §6.7).
 *
 * <p><b>질의는 셋이다.</b> 머리(작품·레이팅), 경기 전부, 상대들의 해시태그. 경기마다 상대를
 * 따로 물으면 100경기짜리 작품에 질의가 100번이다.
 *
 * <p><b>레이팅은 {@code rating_history} 에서 읽는다.</b> 지금 값으로 과거를 말하면 안 된다 —
 * 「나보다 200 낮은 상대에게 졌다」는 <b>그때</b> 200이 낮았다는 뜻이다. 그 표가 투표마다
 * 한 줄씩 쌓여 있어서 다시 계산할 필요가 없다.
 */
public interface WorkReportQuery {

	/**
	 * 리포트 한 장에 필요한 것을 한 번에 모은다 — 조각을 주인 서비스에서 받을 때(결정 #37 §6) 같은 조각을 여러 번 부르지 않게.
	 *
	 * <p>내 작품인지까지 본다. 남의 작품·활동 중이 아닌 작품·대표 화풍이 없는 작품이면 비어 있다 — 404 로 답해야 한다.
	 */
	Optional<Report> load(long artworkId, long ownerId);

	/**
	 * @param matches  이 작품이 치른 경기 전부. 오래된 것부터
	 * @param hashtags 상대 작품별 해시태그. 스타일은 빼고 받는다 — 같은 스타일끼리만 붙어서 판정이 안 된다
	 */
	record Report(Head head, List<Match> matches, Map<Long, Set<String>> hashtags) {
	}

	/**
	 * @param objectKey  썸네일 키. 주소는 서명이 붙으므로 서비스에서 푼다
	 * @param styleTagId 대표 화풍
	 */
	record Head(
			long artworkId,
			String objectKey,
			long styleTagId,
			long ratingMilli,
			long wins,
			long losses,
			long matchCount
	) {
	}

	/**
	 * 경기 한 판.
	 *
	 * @param myRatingAfter    그 경기를 치르고 난 내 레이팅. 추이의 세로축이다
	 * @param myRatingBefore   그 경기 직전 내 레이팅
	 * @param oppRatingBefore  그 경기 직전 상대 레이팅. 구간·접전 판정이 이 둘의 차다
	 * @param oppHidden        상대가 숨긴 작품이면 썸네일을 안 준다. 전적은 남긴다
	 */
	record Match(
			long voteId,
			Instant at,
			boolean won,
			long myRatingBefore,
			long myRatingAfter,
			long oppArtworkId,
			String oppObjectKey,
			boolean oppHidden,
			String oppHandle,
			String oppNickname,
			long oppRatingBefore
	) {
	}

}
