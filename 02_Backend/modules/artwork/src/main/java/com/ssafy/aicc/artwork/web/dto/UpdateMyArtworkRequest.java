package com.ssafy.aicc.artwork.web.dto;

import java.util.List;

import com.ssafy.aicc.artwork.domain.PromptVisibility;

import jakarta.validation.constraints.Size;

/**
 * 출품한 작품의 메타데이터 수정. WRK-08 · WRK-09 · WRK-13
 *
 * <p><b>보낸 것만 바꾼다.</b> {@code null} 은 「건드리지 말라」는 뜻이다. 화면이 해시태그만
 * 고쳤을 때 설명을 같이 보내게 만들면, 그 사이에 다른 창에서 고친 설명을 덮어쓴다.
 *
 * <p>그래서 <b>지우는 방법을 값으로 따로 준다</b> — 부재와 {@code null} 을 Jackson 이
 * 구분해주지 않으므로 「비우기」에 {@code null} 을 쓸 수 없다.
 *
 * <table>
 *   <caption>지우는 방법</caption>
 *   <tr><th>필드</th><th>건드리지 않음</th><th>비우기</th></tr>
 *   <tr><td>{@code description}</td><td>{@code null} 또는 키 없음</td><td>{@code ""}</td></tr>
 *   <tr><td>{@code hashtags}</td><td>{@code null} 또는 키 없음</td><td>{@code []}</td></tr>
 * </table>
 *
 * <p>{@code promptVisibility} 는 비울 수 없다 — 셋 중 하나여야 한다. 프롬프트를 감추려면
 * {@code PRIVATE} 을 보낸다.
 *
 * <p>대표 스타일은 여기 없다. 변경이 1회로 제한되고(`primary_style_override_count`) 첫 경기
 * 후에는 막히므로(D19) 남은 횟수와 실패 사유를 따로 말해야 한다. 부분 수정과 섞으면
 * 「태그만 고쳤는데 스타일 때문에 409」가 된다.
 */
public record UpdateMyArtworkRequest(
		@Size(max = 500) String description,
		@Size(max = 10) List<@Size(max = 100) String> hashtags,
		PromptVisibility promptVisibility,
		String promptPriceRaw
) {

	/** 하나라도 보냈는가. 빈 본문을 200 으로 돌려주면 「고쳐졌다」고 오해한다 */
	public boolean isEmpty() {
		return description == null
				&& hashtags == null
				&& promptVisibility == null
				&& (promptPriceRaw == null || promptPriceRaw.isBlank());
	}
}
