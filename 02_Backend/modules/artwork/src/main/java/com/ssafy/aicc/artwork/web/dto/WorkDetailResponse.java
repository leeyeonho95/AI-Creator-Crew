package com.ssafy.aicc.artwork.web.dto;

import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import com.ssafy.aicc.artwork.domain.PromptVisibility;

public record WorkDetailResponse(
		String workId,
		String title,
		String mediumUrl,
		String originalUrl,
		int width,
		int height,
		CreatorResponse creator,
		String styleId,
		List<String> subStyleIds,
		List<String> hashtags,
		String description,
		Integer rating,
		int matchCount,
		Double winRate,
		Integer styleRank,
		PromptResponse prompt,
		String status,
		boolean isHidden,
		boolean isMine,
		OffsetDateTime createdAt
) {

	public record CreatorResponse(String userId, String nickname, String profileImage, boolean isMentor) {
	}

	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record PromptResponse(String visibility, String text, String model, String price) {
		public static PromptResponse publicPrompt(String text, String model) {
			return new PromptResponse("public", text, model, null);
		}

		public static PromptResponse forSale(BigInteger price) {
			return new PromptResponse("for_sale", null, null, price.toString());
		}

		public static PromptResponse privatePrompt() {
			return new PromptResponse("private", null, null, null);
		}

		/**
		 * 주인이 자기 작품을 볼 때. <b>공개 범위와 무관하게 본문을 싣는다.</b>
		 *
		 * <p>공개 범위는 <b>남에게 감추는 규칙이지 주인에게 감추는 규칙이 아니다.</b>
		 * 전에는 생성물이 {@code PRIVATE} 로 만들어지는 탓에 <b>자기가 쓴 프롬프트를 자기가
		 * 못 봤다</b> — 스튜디오에서 만든 그림을 등록하려고 확인 화면에 가면 모델·프롬프트
		 * 칸이 비어 있었고, 그대로 등록하면 「반영이 안 된다」로 보였다.
		 *
		 * <p>{@code visibility} 는 <b>진짜 값을 그대로 보낸다.</b> 주인이라고 {@code public}
		 * 으로 바꿔 보내면 화면이 「이미 공개했다」로 읽어 공개 범위 선택이 어긋난다.
		 *
		 * <p>판매 중이면 가격도 같이 싣는다. 주인은 자기가 얼마에 걸어 뒀는지 알아야 한다.
		 */
		public static PromptResponse forOwner(
				PromptVisibility visibility, String text, String model, BigInteger price) {
			String wire = visibility == null ? "private" : switch (visibility) {
				case PUBLIC -> "public";
				case FOR_SALE -> "for_sale";
				case PRIVATE -> "private";
			};
			return new PromptResponse(
					wire, text, model,
					visibility == PromptVisibility.FOR_SALE && price != null ? price.toString() : null);
		}
	}
}
