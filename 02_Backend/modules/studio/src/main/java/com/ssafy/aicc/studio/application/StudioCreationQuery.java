package com.ssafy.aicc.studio.application;

import java.time.Instant;
import java.util.List;

/**
 * 내 생성 목록을 Studio 표에서만 읽는다(MSA 5단계). 작품 쪽 상태(숨김·철회·유해 판정)는
 * {@link GeneratedArtworkStatePort} 로 따로 묻고 {@link StudioCreationQueryService} 가 거른다.
 */
public interface StudioCreationQuery {

	/**
	 * 성공한 잡만, 최근 것부터.
	 *
	 * @param from  이 시각 이후에 만든 것만. 호출자가 <b>KST 자정</b>으로 만든다
	 * @param limit 최대 건수. 화면 스키마에 페이지 칸이 없어(`z.array` 하나) 서버가 상한을 건다
	 */
	List<StudioCreationRow> findMine(long userId, Instant from, int limit);

	/**
	 * 질의 결과 한 줄. URL 은 아직 만들지 않는다 — presign 은 {@link GeneratedImageUrlPort} 의 일이고, TTL 정책이
	 * 그쪽에 모여 있다.
	 */
	record StudioCreationRow(
			long artworkId,
			String outputKey,
			Integer width,
			Integer height,
			String prompt,
			String modelName,
			Instant createdAt
	) {
	}
}
