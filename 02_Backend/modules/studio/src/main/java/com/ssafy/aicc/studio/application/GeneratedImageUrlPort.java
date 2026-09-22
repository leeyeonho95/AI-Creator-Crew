package com.ssafy.aicc.studio.application;

/**
 * 생성 결과의 열람 주소.
 *
 * <p>갤러리와 TTL을 분리한다. 프론트는 `done` 응답을 컴포넌트 상태에 들고 있고 갱신 경로가
 * 없어서, 기본 10분을 쓰면 <b>화면에 떠 있던 그림이 10분 뒤 403으로 깨진다</b>
 * (설계 문서 4절 ⚠️).
 */
public interface GeneratedImageUrlPort {

	String mediumUrl(String objectKey);
}
