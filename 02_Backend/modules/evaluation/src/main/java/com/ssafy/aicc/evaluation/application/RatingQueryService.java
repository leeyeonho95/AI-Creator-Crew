package com.ssafy.aicc.evaluation.application;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.rating.RatingCalculator;
import com.ssafy.aicc.evaluation.repository.ArtworkRatingRepository;

/**
 * 작품 Rating 조회(api.md 3.1). 읽기 전용이며 `artwork_ratings` 행을 만들지 않는다.
 * 행 생성은 첫 투표 트랜잭션에서만 일어난다({@link VotePickTransaction}).
 */
@Service
public class RatingQueryService {

	private final ArtworkRatingRepository ratingRepository;
	private final ArtworkStatusLookup statusLookup;
	private final RatingCalculator ratingCalculator;

	public RatingQueryService(
			ArtworkRatingRepository ratingRepository,
			ArtworkStatusLookup statusLookup,
			RatingCalculator ratingCalculator
	) {
		this.ratingRepository = ratingRepository;
		this.statusLookup = statusLookup;
		this.ratingCalculator = ratingCalculator;
	}

	/**
	 * 업로드가 끝나지 않은 작품과 없는 작품은 {@code RESOURCE_NOT_FOUND}다. 내려간 작품과 숨긴 작품은
	 * 조회할 수 있다. Rating은 갤러리 노출과 별개로 남는 기록이기 때문이다.
	 */
	@Transactional(readOnly = true)
	public ArtworkRatingView ofArtwork(long artworkId) {
		if (!statusLookup.isUploadCompleted(artworkId)) {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
		}
		return ratingRepository.findById(artworkId)
				.map(ArtworkRatingView::of)
				.orElseGet(() -> ArtworkRatingView.measuring(artworkId, ratingCalculator.algorithmVersion()));
	}
}
