package com.ssafy.aicc.common.artwork;

/**
 * 같은 프로세스 안에 있는 작품 이벤트 읽기 모델(예: Evaluation 의 후보 작품). Artwork 의 outbox relay 가 HTTP 없이
 * 바로 넘긴다 — app 단독 배포에서 쓰는 길이다. Artwork 모듈과 소비 모듈이 서로를 import 하지 않도록 계약을 여기 둔다.
 *
 * <p>relay 가 연 트랜잭션 안에서 불린다. 반영과 outbox 행 닫기가 같이 커밋된다.
 */
public interface LocalArtworkEventSink {

	/**
	 * @param payload 작품 스냅샷 JSON(버전·deleted 포함). HTTP 로 보내는 payload 와 같다
	 * @return 반영했거나 이미 반영돼 있으면 true. 계약을 어긴 이벤트라 받지 않았으면 false
	 */
	boolean accept(String eventId, String eventType, String payload);
}
