package com.ssafy.aicc.artwork.adapter;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.service.MyArtworkQuery;
import com.ssafy.aicc.evaluation.readmodel.ArtworkRatingQueries;
import com.ssafy.aicc.evaluation.readmodel.ArtworkRatingQueries.SubmittedFilter;

/**
 * {@link MyArtworkQuery} 의 같은 프로세스 구현. 목록·Rating·순위는 Evaluation 의 {@link ArtworkRatingQueries} 가
 * 읽기 모델로 계산한다(MSA 4단계). artwork-service 는 같은 값을 Evaluation 내부 API 로 받는다(결정 #18).
 */
@Component
class JdbcMyArtworkQuery implements MyArtworkQuery {

	private final ArtworkRatingQueries ratings;

	JdbcMyArtworkQuery(ArtworkRatingQueries ratings) {
		this.ratings = ratings;
	}

	@Override
	public Page findSubmitted(long creatorId, Long styleId, Filter filter, int offset, int limit) {
		ArtworkRatingQueries.SubmittedPage page = ratings.submitted(creatorId, styleId,
				SubmittedFilter.valueOf(filter.name()), offset, limit);
		return new Page(page.rows().stream()
				.map(row -> new Row(row.artworkId(), row.title(), row.imageObjectKey(), row.width(), row.height(),
						row.styleId(), row.rating(), row.matchCount(), row.styleRank(), row.hidden(), row.createdAt()))
				.toList(), page.total());
	}
}
