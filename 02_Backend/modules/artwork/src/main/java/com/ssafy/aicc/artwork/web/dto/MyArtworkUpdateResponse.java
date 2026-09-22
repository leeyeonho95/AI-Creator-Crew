package com.ssafy.aicc.artwork.web.dto;

import java.util.List;

/**
 * 수정 후의 실제 값. 보낸 것만 돌려주지 않고 <b>넷 전부</b> 돌려준다.
 *
 * <p>화면이 저장 직후 무엇이 남았는지 알아야 한다. 해시태그는 서버가 정규화하므로
 * ({@code #새벽 } → {@code 새벽}) 보낸 문자열과 저장된 코드가 다르다 — 응답을 그대로
 * 그리면 화면과 DB 가 어긋나지 않는다.
 *
 * <p>{@code promptVisibility} 는 <b>소문자</b>다. 요청은 대문자 enum 인데 응답만 소문자인
 * 것이 헷갈리지만, {@code WorkDetailResponse.PromptResponse} 가 이미 그렇게 내려주고 있어
 * 화면이 두 규칙을 들고 있지 않도록 맞춘다.
 */
public record MyArtworkUpdateResponse(
		String workId,
		String description,
		List<String> hashtags,
		String promptVisibility,
		String promptPrice
) {
}
