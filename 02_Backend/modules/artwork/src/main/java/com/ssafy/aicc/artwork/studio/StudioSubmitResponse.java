package com.ssafy.aicc.artwork.studio;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 출품 결과. 프론트가 {@code UploadAckSchema.partial()} 로 읽는다 — <b>전부 선택</b>이라
 * 빈 객체여도 화면은 안 깨진다.
 *
 * <p>그래도 채워 보낸다. 화면이 「내 작품」으로 넘어간 뒤 같은 값을 다시 묻지 않아도 된다.
 */
public record StudioSubmitResponse(
		@Schema(description = "출품한 작품 id", example = "415") String workId,
		@Schema(description = "화면용 URL", nullable = true) String mediumUrl,
		@Schema(description = "가로", example = "1024") Integer width,
		@Schema(description = "세로", example = "1024") Integer height
) {
}
