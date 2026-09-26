package com.ssafy.aicc.evaluation.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.readmodel.ArtworkRatingQueries;
import com.ssafy.aicc.evaluation.readmodel.ArtworkRatingQueries.RatedPage;
import com.ssafy.aicc.evaluation.readmodel.ArtworkRatingQueries.RatingSummary;
import com.ssafy.aicc.evaluation.readmodel.ArtworkRatingQueries.Standing;

/**
 * artwork-service 가 작품 화면에 붙이는 Evaluation 값(Rating 요약·Rating 순 페이지·번호별 Rating·경기 수) — 결정 #18 의
 * 계약. 3b 에는 app 이 답했고, 4단계부터 이 모듈이 답한다(app·evaluation-service 모두). 응답 JSON 모양은 그대로다.
 *
 * <p>키는 여기서 본다(필터·원본 URI 접두사로 막지 않는다). 키가 비면 모든 요청을 거절하되 기동은 막지 않는다.
 */
@RestController
class EvaluationArtworkInternalController {

	private static final Logger log = LoggerFactory.getLogger(EvaluationArtworkInternalController.class);

	/** 한 페이지 상한. 갤러리·내 작품 화면이 쓰는 크기보다 넉넉하다 */
	static final int MAX_LIMIT = 100;

	/** 번호별 조회 한 번 상한. 부른 쪽이 나눠 보낸다 */
	static final int MAX_STANDINGS = 500;

	private final ArtworkRatingQueries ratings;
	private final byte[] expectedKey;

	EvaluationArtworkInternalController(
			ArtworkRatingQueries ratings,
			@Value("${aicc.evaluation.internal-api.key:${AICC_SERVICE_INTERNAL_KEY:}}") String key
	) {
		this.ratings = ratings;
		this.expectedKey = key == null || key.isBlank() ? null : key.getBytes(StandardCharsets.UTF_8);
		if (expectedKey == null) {
			log.warn("AICC_SERVICE_INTERNAL_KEY 가 없어 작품 Rating 내부 API 가 모든 요청을 거절한다");
		}
	}

	/** 행이 없으면(경기 0회) {@code summary} 가 null 이다 */
	@GetMapping("/internal/v1/evaluation/artworks/{artworkId}/rating")
	ApiResponse<RatingResponse> rating(
			@PathVariable("artworkId") long artworkId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		requireKey(key);
		return ApiResponse.of(new RatingResponse(ratings.summary(artworkId).orElse(null), ratings.hasAnyMatch(artworkId)));
	}

	/** 갤러리 {@code sort=rating}. cursor 는 앞 응답의 {@code nextCursor} 를 그대로 돌려받는다 */
	@GetMapping("/internal/v1/evaluation/artworks/rank-eligible")
	ApiResponse<RatedPage> rankEligible(
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestParam(name = "styleTagId", required = false) Long styleTagId,
			@RequestParam(name = "hashtag", required = false) List<String> hashtags,
			@RequestParam(name = "cursor", required = false) String cursor,
			@RequestParam(name = "limit") int limit
	) {
		requireKey(key);
		requireLimit(limit);
		return ApiResponse.of(ratings.rankEligible(styleTagId, hashtags == null ? List.of() : hashtags, cursor, limit));
	}

	/**
	 * 번호별 Rating·경기 수·화풍 안 순위. 내 작품 목록(Artwork)이 자기 표로 만든 목록에 숫자를 붙인다. 경기를 치르지 않은
	 * 작품은 {@code items} 에 없다.
	 */
	@PostMapping("/internal/v1/evaluation/artworks/standings:batch-get")
	ApiResponse<StandingList> standings(
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody(required = false) StandingsRequest request
	) {
		requireKey(key);
		if (request == null || request.artworkIds() == null || request.artworkIds().size() > MAX_STANDINGS
				|| request.artworkIds().stream().anyMatch(id -> id == null || id <= 0)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "artworkIds must be 1.." + MAX_STANDINGS + " ids");
		}
		List<Long> rankIds = request.rankIds() == null ? List.of()
				: request.rankIds().stream().filter(id -> id != null && request.artworkIds().contains(id)).toList();
		if (rankIds.size() > MAX_LIMIT) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "rankIds must not exceed " + MAX_LIMIT);
		}
		return ApiResponse.of(new StandingList(
				List.copyOf(ratings.standings(new java.util.LinkedHashSet<>(request.artworkIds()), rankIds).values())));
	}

	private void requireKey(String key) {
		if (expectedKey == null || key == null
				|| !MessageDigest.isEqual(expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
	}

	private static void requireLimit(int limit) {
		if (limit < 1 || limit > MAX_LIMIT) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "limit must be 1.." + MAX_LIMIT);
		}
	}

	record StandingsRequest(List<Long> artworkIds, List<Long> rankIds) {
	}

	record StandingList(List<Standing> items) {
	}

	/** @param hasAnyMatch 대표 스타일 변경 금지(D19) 판정용. summary 가 있어도 경기 0회면 false */
	record RatingResponse(RatingSummary summary, boolean hasAnyMatch) {
	}
}
