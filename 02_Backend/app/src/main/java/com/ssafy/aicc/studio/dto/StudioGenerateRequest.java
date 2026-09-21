package com.ssafy.aicc.studio.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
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
		@Positive int resolution
) {

	public String negativeOrEmpty() {
		return negative == null ? "" : negative;
	}
}
