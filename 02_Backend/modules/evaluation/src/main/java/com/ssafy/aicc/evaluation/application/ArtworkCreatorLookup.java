package com.ssafy.aicc.evaluation.application;

import java.util.Collection;
import java.util.Map;

/**
 * 작품이 누구 것인지만 찾는 포트. 월별 창작자 랭킹이 쓴다.
 *
 * <p>{@link ArtworkSummaryLookup}과 따로 둔 이유는 <b>거르는 기준이 다르기 때문</b>이다. 그쪽은
 * 공개 작품만 돌려준다 — 화면에 썸네일을 내보내는 용도라 그래야 한다. 여기는 점수를 내는 데
 * 쓰므로 숨김·내려간 작품도 나와야 한다. 그 달에 이미 치른 경기는 숨긴다고 없어지지 않는다.
 *
 * <p>대신 {@code displayable}을 같이 준다. 대표 작품 썸네일은 공개 작품 중에서만 골라야 하는데,
 * 조회를 두 번 하지 않으려면 이 값이 필요하다.
 */
public interface ArtworkCreatorLookup {

	/** 작품 id → 그 작품의 창작자. 없는 작품은 결과에 없다. */
	Map<Long, ArtworkCreator> findCreators(Collection<Long> artworkIds);

	/**
	 * @param displayable 공개 상태({@code ACTIVE}이고 숨기지 않음)인가. 대표 작품을 고를 때만 쓴다
	 */
	record ArtworkCreator(
			long artworkId,
			long creatorId,
			String nickname,
			boolean isMentor,
			/** 프로필 사진 주소. 어댑터가 서명까지 풀어서 담는다. 안 올렸으면 null */
			String profileImage,
			boolean displayable
	) {
	}
}
