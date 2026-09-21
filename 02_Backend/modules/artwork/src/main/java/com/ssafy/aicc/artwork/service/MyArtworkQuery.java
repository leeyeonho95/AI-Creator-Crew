package com.ssafy.aicc.artwork.service;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 현재 사용자의 출품 작품 목록 조회 포트.
 *
 * <p>Rating 테이블은 evaluation 모듈 소유이므로 실제 조인은 app 어댑터가 담당한다.
 */
public interface MyArtworkQuery {

	Page findSubmitted(long creatorId, Long styleId, Filter filter, int offset, int limit);

	enum Filter {
		ALL,
		RANKED,
		MEASURING,
		HIDDEN
	}

	record Row(
			long artworkId,
			String imageObjectKey,
			int width,
			int height,
			long styleId,
			Integer rating,
			long matchCount,
			Integer styleRank,
			boolean hidden,
			OffsetDateTime createdAt
	) {
	}

	record Page(List<Row> rows, long total) {
		public Page {
			rows = List.copyOf(rows);
		}
	}
}
