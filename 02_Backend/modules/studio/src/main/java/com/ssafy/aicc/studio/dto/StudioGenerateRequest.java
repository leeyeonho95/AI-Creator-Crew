package com.ssafy.aicc.studio.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * 생성 요청 본문. 프론트 `GenerateInput` 과 필드 이름이 같아야 한다.
 *
 * <p>치수·스텝·cfg는 받지 않는다. `modelId`·`aspect`·`resolution` 만 주면 AI 서버의
 * 레지스트리가 정한다 — 표가 두 곳에 있으면 한쪽만 고쳤을 때 티가 안 난다.
 */
public record StudioGenerateRequest(
		@Schema(description = "모델 id", example = "sdxl-base")
		@NotBlank String modelId,

		@Schema(description = "영어 프롬프트. 한국어는 coach.* 가 먼저 옮긴다",
				example = "a watercolor cat, soft light")
		@NotBlank @Size(max = 2000) String prompt,

		@Schema(description = "제외할 요소. 없으면 빈 문자열", example = "")
		@Size(max = 2000) String negative,

		@Schema(description = "화면 비율. 모델이 지원하는 값이어야 한다", example = "16:9")
		@NotBlank String aspect,

		@Schema(description = "짧은 변 기준 해상도", example = "1024")
		@Positive int resolution,

		/**
		 * 같은 그림을 다시 뽑고 싶을 때. <b>안 보내면 서버가 정한다.</b>
		 *
		 * <p>전에는 이 칸이 없었다. 화면은 보내고 있었는데(`GenerateInput.seed`) Spring 이
		 * 모르는 필드를 조용히 버려서 「같은 시드로 다시」가 동작하지 않았다.
		 *
		 * <p>⚠️ 시드가 같아도 모델·비율·해상도가 하나라도 다르면 다른 그림이 나온다.
		 * 재현하려면 나머지도 그대로 보내야 한다.
		 */
		@Schema(description = "재현용 시드. 비우면 서버가 정한다", example = "42")
		@PositiveOrZero Long seed
) {

	public String negativeOrEmpty() {
		return negative == null ? "" : negative;
	}
}
