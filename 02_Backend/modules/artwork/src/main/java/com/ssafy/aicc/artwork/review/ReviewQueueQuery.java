package com.ssafy.aicc.artwork.review;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import com.ssafy.aicc.artwork.domain.RejectReason;

/**
 * 검수 대기열 조회(SC-30).
 *
 * <p>모듈 경계를 넘는 조인이라 JPA 로 짜지 않는다 — 작품·태그·사용자·분석 잡·검수 결정이
 * 각각 다른 모듈에 있고, 서로의 Entity 를 알지 못한다.
 */
public interface ReviewQueueQuery {

	/** 화면의 탭 셋. {@code APPEAL} 은 이의신청 표가 없어 늘 비어 있다. */
	enum Tab {
		PENDING,
		APPEAL,
		DONE
	}

	List<Row> find(Tab tab, int limit);

	/**
	 * 한 건. 방금 처리한 작품을 돌려줄 때 쓴다.
	 *
	 * <p>목록에서 골라내지 않는 이유는 페이지 밖으로 밀려날 수 있어서다. 탭 조건도 걸지 않는다 —
	 * 부르는 쪽이 이미 그 작품을 특정했다.
	 */
	Optional<Row> findOne(long artworkId);

	Counts counts();

	record Counts(long pending, long appeal, long done) {
	}

	/**
	 * @param scores  ML moderation 점수. {@code engine=clip} 에는 판정기가 없어 늘 비어 있고,
	 *                그때 0 으로 내려간다 — 「0 이라서 안전하다」가 아니라 <b>판정이 없다</b>는 뜻이다
	 */
	record Row(
			long artworkId,
			String imageObjectKey,
			int width,
			int height,
			long creatorId,
			String creatorNickname,
			String creatorHandle,
			Long styleId,
			String origin,
			BigDecimal sexual,
			BigDecimal violence,
			BigDecimal hate,
			long priorRejections,
			OffsetDateTime submittedAt,
			Boolean decisionApproved,
			RejectReason decisionReason,
			String decisionNote,
			OffsetDateTime decidedAt
	) {
	}
}
