package com.ssafy.aicc.artwork.adapter;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.service.ArtworkRatingLookup;
import com.ssafy.aicc.evaluation.readmodel.ArtworkRatingQueries;

/**
 * {@link ArtworkRatingLookup} 의 같은 프로세스 구현. 계산은 Evaluation 의 {@link ArtworkRatingQueries} 가 한다(MSA
 * 4단계 — 읽기 모델 기준). artwork-service 는 같은 값을 Evaluation 내부 API 로 받는다(결정 #18).
 */
@Component
class JdbcArtworkRatingLookup implements ArtworkRatingLookup {

	private final ArtworkRatingQueries ratings;

	JdbcArtworkRatingLookup(ArtworkRatingQueries ratings) {
		this.ratings = ratings;
	}

	@Override
	public Optional<RatingSummary> findSummary(long artworkId) {
		return ratings.summary(artworkId)
				.map(summary -> new RatingSummary(summary.rating(), summary.matchCount(), summary.winRate(),
						summary.styleRank()));
	}

	@Override
	public boolean hasAnyMatch(long artworkId) {
		return ratings.hasAnyMatch(artworkId);
	}

	@Override
	public RatedPage findRankEligible(Long styleTagId, List<String> hashtagCodes, String cursor, int limit) {
		ArtworkRatingQueries.RatedPage page = ratings.rankEligible(styleTagId, hashtagCodes, cursor, limit);
		return new RatedPage(page.artworkIds(), page.nextCursor(), page.hasNext(), page.total());
	}

	@Override
	public Map<Long, Standing> findStandings(Collection<Long> artworkIds, Collection<Long> rankIds) {
		Map<Long, Standing> standings = new LinkedHashMap<>();
		ratings.standings(artworkIds, rankIds).forEach((id, standing) -> standings.put(id, new Standing(
				standing.rating(), standing.matchCount(), standing.styleRank(), standing.rankEligible(),
				standing.measuring())));
		return standings;
	}
}
