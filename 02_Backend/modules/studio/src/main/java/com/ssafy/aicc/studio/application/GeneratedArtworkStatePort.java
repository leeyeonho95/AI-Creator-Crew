package com.ssafy.aicc.studio.application;

import java.util.Collection;
import java.util.Map;

/**
 * 생성물 작품의 지금 상태(MSA 5단계). 작품은 Artwork 소유라 Studio 가 표를 JOIN 하지 않고 번호로 묻는다 — 같은
 * 프로세스의 app 은 Artwork 서비스로, studio-service 는 {@code POST /internal/v1/artworks/summaries:batch-get} 으로.
 *
 * <p><b>트랜잭션 안에서 부르지 않는다.</b> 원격 구현은 HTTP 를 기다린다.
 */
public interface GeneratedArtworkStatePort {

	/** @return 있는 작품만 담는다. 없는 번호(지워진 작품)는 빠진다 */
	Map<Long, ArtworkState> find(Collection<Long> artworkIds);

	/** @param status {@code artworks.status} 그대로 */
	record ArtworkState(String status, boolean hidden) {

		/** 목록에 보일 작품. 분석 중({@code ANALYSIS_PENDING})도 넣는다 — 출품 흐름이 분석을 기다리지 않는다 */
		public boolean listed() {
			return "ACTIVE".equals(status) || "ANALYSIS_PENDING".equals(status);
		}
	}
}
