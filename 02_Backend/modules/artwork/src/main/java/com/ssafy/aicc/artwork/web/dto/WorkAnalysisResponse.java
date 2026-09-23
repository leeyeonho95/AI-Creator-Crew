package com.ssafy.aicc.artwork.web.dto;

import java.time.OffsetDateTime;
import java.util.List;

public record WorkAnalysisResponse(
		String workId,
		String artworkStatus,
		String jobStatus,
		int revision,
		String taggingStatus,
		String moderationDecision,
		boolean retryable,
		OffsetDateTime updatedAt,
		List<AppliedTag> tags,
		/**
		 * 등록 화면이 읽는 블록(프론트 `ClassificationSchema`).
		 *
		 * <p>위의 칸들은 <b>운영 진단용</b>이다 — 잡 상태·재시도 가능 여부처럼 사람이 보는 값이다.
		 * 화면은 「대표 화풍이 무엇이고 얼마나 확신하나」만 알면 된다. 두 관심사를 한 응답에
		 * 담되 모양은 나눠 둔다. 새 경로를 파지 않는 이유는 <b>폴링 대상이 하나여야</b>
		 * 화면이 「분석 끝났나」와 「결과가 뭔가」를 한 번에 묻기 때문이다.
		 */
		Classification classification
) {
	public record AppliedTag(String code, String name, String category, boolean primaryStyle) {
	}

	/**
	 * @param primary         대표 화풍. <b>null 이면 AI 가 판단하지 못한 것</b>이고, 그때는
	 *                        사용자가 직접 고르며 변경 횟수를 소모하지 않는다(명세 §8.5)
	 * @param candidates      확신이 낮을 때의 후보. <b>지금은 늘 비어 있다</b> — 대표 외 후보
	 *                        화풍을 저장하지 않는다. 화면 스키마가 「비어 있으면 서버가 확신한
	 *                        것」으로 읽으므로 거짓말이 아니다
	 * @param styleChangeLeft 대표 화풍을 바꿀 수 있는 남은 횟수. <b>지금은 1 고정</b>이다 —
	 *                        변경 횟수를 세는 컬럼이 없다
	 */
	public record Classification(
			StyleGuess primary,
			List<StyleGuess> candidates,
			List<String> secondary,
			List<String> tags,
			Safety safety,
			int styleChangeLeft
	) {

		public record StyleGuess(String styleId, double confidence) {
		}

		/** @param verdict `pass` · `review` · `block` */
		public record Safety(String verdict, String reason) {
		}
	}
}
