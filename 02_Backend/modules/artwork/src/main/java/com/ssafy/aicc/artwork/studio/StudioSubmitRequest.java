package com.ssafy.aicc.artwork.studio;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/**
 * 스튜디오 출품 요청. 프론트 `SubmitInput` 에서 {@code workId} 를 뺀 모양이다.
 *
 * <p>⚠️ <b>{@code promptVisibility} 가 소문자다.</b> 파일 업로드 경로
 * ({@code POST /api/works})는 대문자({@code PUBLIC}·{@code FOR_SALE}·{@code PRIVATE})를
 * 받는데 이 경로만 소문자로 온다. 프론트가 그렇게 보내고 있어 화면을 고치지 않는 한
 * 여기서 맞춘다.
 *
 * <p>전부 선택이다. 화면이 「나중에 채우기」를 허용하므로 빈 값으로도 출품된다 —
 * <b>출품의 본질은 숨김을 푸는 것</b>이고 나머지는 부속이다.
 */
public record StudioSubmitRequest(
		/*
		 * 올리는 사람이 붙인 이름.
		 *
		 * **전에는 이 칸이 없었다.** 그래서 스튜디오로 만든 작품의 제목이 생성 프롬프트
		 * 그대로였다 — 갤러리 카드에 "A photograph of a duck on a lake." 가 걸렸다.
		 * 파일로 올리는 길(`POST /api/works`)은 처음부터 제목을 받고 있었다.
		 *
		 * 상한은 파일 경로와 **같은 150자**다. 화면은 15자로 끊지만 서버 한도를 화면에
		 * 맞추지 않는다 — 옛 데이터가 이미 길다.
		 */
		@Schema(description = "작품 제목. 안 보내면 생성 때 값을 그대로 둔다", nullable = true)
		@Size(max = 150) String title,

		@Schema(description = "AI 가 정한 대표 화풍 id. 사용자는 못 고른다", example = "2")
		String styleId,

		@Schema(description = "해시태그. 사람이 손본 것이다")
		@Size(max = 10) List<String> tags,

		@Schema(description = "작품 설명", nullable = true)
		@Size(max = 500) String description,

		@Schema(description = "쓴 모델 이름. 생성 때 값을 고쳤으면 덮는다", nullable = true)
		@Size(max = 150) String model,

		@Schema(description = "프롬프트. 생성 때 값을 고쳤으면 덮는다", nullable = true)
		@Size(max = 2000) String prompt,

		@Schema(description = "public | for_sale | private", example = "public")
		String promptVisibility,

		@Schema(description = "판매일 때만. 최소 단위 정밀도 때문에 문자열이다", nullable = true)
		String promptPrice
) {
}
