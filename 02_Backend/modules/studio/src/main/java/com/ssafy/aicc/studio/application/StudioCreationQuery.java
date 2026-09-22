package com.ssafy.aicc.studio.application;

import java.time.Instant;
import java.util.List;

/**
 * 내 생성 목록을 읽는다.
 *
 * <p>포트로 빼는 이유는 <b>`artworks.hidden` 이 이 모듈 밖에 있기 때문</b>이다. 출품 여부가
 * 작품 쪽 상태라 JPA 로는 조인할 수 없다. 작품 모듈에 의존을 걸면 스튜디오가 작품의 도메인
 * 규칙까지 끌고 들어오므로, 읽기 전용 질의 하나만 어댑터로 내보낸다
 * (`MyArtworkQuery` 가 같은 이유로 같은 모양이다).
 */
public interface StudioCreationQuery {

	/**
	 * @param from  이 시각 이후에 만든 것만. 호출자가 <b>KST 자정</b>으로 만든다
	 * @param limit 최대 건수. 화면 스키마에 페이지 칸이 없어(`z.array` 하나) 서버가 상한을 건다
	 */
	List<StudioCreationRow> findMine(long userId, Instant from, int limit);

	/**
	 * 질의 결과 한 줄. URL 은 아직 만들지 않는다 — presign 은 어댑터가 아니라
	 * {@link GeneratedImageUrlPort} 의 일이고, TTL 정책이 그쪽에 모여 있다.
	 */
	record StudioCreationRow(
			long artworkId,
			String outputKey,
			Integer width,
			Integer height,
			String prompt,
			String modelName,
			Instant createdAt,
			boolean hidden
	) {
	}
}
