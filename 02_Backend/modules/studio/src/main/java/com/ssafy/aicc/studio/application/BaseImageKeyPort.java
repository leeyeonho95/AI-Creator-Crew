package com.ssafy.aicc.studio.application;

import java.util.Optional;

/**
 * 「기준 그림에서 고치기」가 쓸 그림의 저장 키.
 *
 * <p><b>base64 를 나르지 않는다.</b> 1024급 PNG 는 base64 로 수 MB 라, Spring 과 RabbitMQ 를
 * 그대로 지나가면 브로커가 그 크기를 들고 있게 된다. 큐에는 <b>키만</b> 오가고 05_ML 이
 * MinIO 에서 직접 꺼낸다({@code generation/router.py} 의 {@code init_key} 경로).
 *
 * <p><b>남의 그림은 못 쓴다.</b> 구현이 작성자를 함께 확인한다 — 안 그러면 순차 id 를 찍어
 * 남의 비공개 작품을 기준으로 삼아 그 구도를 되살려낼 수 있다.
 *
 * <p>작품은 artwork 모듈이 들고 있고 도메인 모듈끼리는 Gradle 의존이 막혀 있어, 여기서는
 * 구멍만 뚫고 구현은 {@code app} 에 둔다({@link GeneratedImageUrlPort} 와 같은 판단).
 */
public interface BaseImageKeyPort {

	/**
	 * @param workId  화면이 보낸 작품 id. 숫자가 아니면 빈 값이다
	 * @param ownerId 요청한 사람. 그 사람 작품이 아니면 빈 값이다
	 */
	Optional<String> objectKeyOf(String workId, long ownerId);
}
