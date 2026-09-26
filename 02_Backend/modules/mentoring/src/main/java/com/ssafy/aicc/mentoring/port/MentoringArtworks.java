package com.ssafy.aicc.mentoring.port;

import java.util.Collection;
import java.util.Map;

/**
 * 질문에 붙인 작품의 썸네일·크기(6단계 정책 2). 작품은 Artwork 소유라 표를 읽지 않는다. app 단독이면 같은 프로세스 조회,
 * mentoring-service 면 Artwork 내부 API({@code summaries:batch-get}) 다.
 */
public interface MentoringArtworks {

	/**
	 * @return 번호별 요약. 없는 작품은 빠진다
	 * @throws RuntimeException Artwork 가 응답하지 않으면. 부른 쪽이 작품 칸만 비우고 대화는 보여준다
	 */
	Map<Long, Artwork> find(Collection<Long> artworkIds);

	/** @param objectKey 썸네일(없으면 원본) 오브젝트 키 */
	record Artwork(long artworkId, String objectKey, Integer width, Integer height) {
	}
}
