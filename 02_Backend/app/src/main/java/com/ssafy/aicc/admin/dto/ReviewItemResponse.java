package com.ssafy.aicc.admin.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;

import com.ssafy.aicc.admin.domain.RejectReason;
import com.ssafy.aicc.admin.service.ReviewQueueQuery;

/**
 * 검수 한 건. 프론트 {@code ReviewItemSchema} 와 1:1 이다(SC-30).
 *
 * @param appeal 이의신청. <b>표가 없어 늘 null 이다.</b> 화면은 null 을 「이의신청 없음」으로
 *               읽으므로 거짓말은 아니지만, 이의신청 기능 자체가 아직 없다는 뜻이다
 */
public record ReviewItemResponse(
		String workId,
		String mediumUrl,
		int width,
		int height,
		Creator creator,
		String styleId,
		String source,
		Scores scores,
		long priorRejections,
		OffsetDateTime submittedAt,
		Object appeal,
		Decision decision
) {

	public record Creator(String handle, String nickname) {
	}

	/**
	 * 자동 판정 점수 0~1.
	 *
	 * <p><b>0 은 「안전하다」가 아니라 「판정이 없다」는 뜻일 수 있다.</b>
	 * 배포 기본값인 {@code engine=clip} 에는 유해 판정기가 없어 ML 이 점수를 내지 않는다.
	 * 그래서 이 세 숫자만으로 승인을 자동화하면 안 된다 — 사람이 그림을 봐야 한다.
	 */
	public record Scores(BigDecimal sexual, BigDecimal violence, BigDecimal hate) {
	}

	public record Decision(boolean approved, RejectReason reason, String note, OffsetDateTime at) {
	}

	public static ReviewItemResponse from(ReviewQueueQuery.Row row, String mediumUrl) {
		return new ReviewItemResponse(
				String.valueOf(row.artworkId()),
				mediumUrl,
				row.width(),
				row.height(),
				new Creator(handleOf(row.creatorId()), row.creatorNickname()),
				row.styleId() == null ? null : String.valueOf(row.styleId()),
				// artworks.origin 은 GENERATED·UPLOADED 이고 화면은 STUDIO·UPLOAD 로 부른다.
				// 같은 뜻인데 이름이 다르다 - 여기서 옮긴다.
				"GENERATED".equals(row.origin()) ? "STUDIO" : "UPLOAD",
				new Scores(score(row.sexual()), score(row.violence()), score(row.hate())),
				row.priorRejections(),
				row.submittedAt(),
				null,
				row.decisionApproved() == null ? null : new Decision(
						row.decisionApproved(), row.decisionReason(),
						row.decisionNote() == null ? "" : row.decisionNote(), row.decidedAt()));
	}

	/**
	 * {@code users} 에 handle 컬럼이 없어 {@code "u" + userId} 로 만든다.
	 * {@code MyProfileService.handleOf} 와 <b>같은 규칙</b>이어야 한다 — 관리자 화면에서 본 handle 로
	 * 공개 프로필을 열 수 있어야 하기 때문이다.
	 */
	private static String handleOf(long userId) {
		return "u" + userId;
	}

	private static BigDecimal score(BigDecimal value) {
		return value == null ? BigDecimal.ZERO : value.setScale(2, RoundingMode.HALF_UP);
	}
}
