package com.ssafy.aicc.evaluation.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.service.ArtworkRatingLookup;
import com.ssafy.aicc.artwork.service.ArtworkRatingLookup.RatedPage;
import com.ssafy.aicc.artwork.service.ArtworkRatingLookup.RatingSummary;
import com.ssafy.aicc.artwork.service.MyArtworkQuery;
import com.ssafy.aicc.artwork.service.PromptUnlockLookup;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * artwork-service 가 작품 화면에 붙이는 Evaluation 값(Rating 요약·Rating 순 페이지·내 출품작 목록)과 프롬프트
 * 열람권을 app 에서 읽어 간다(MSA 3b). 계산은 app 의 기존 구현({@code JdbcArtworkRatingLookup},
 * {@code JdbcMyArtworkQuery}, {@code PromptUnlockService})을 그대로 쓴다 — 공개 규칙(RTG-02·04)을 두 곳에서
 * 다시 짜지 않는다. 4단계에서 Evaluation 을 떼어내면 같은 경로를 evaluation-service 가 답한다.
 *
 * <p>키는 여기서 본다(필터·원본 URI 접두사로 막지 않는다). 키가 비면 모든 요청을 거절하되 기동은 막지 않는다.
 */
@RestController
@ConditionalOnProperty(prefix = "aicc.evaluation.artwork-internal-api", name = "enabled", havingValue = "true",
		matchIfMissing = true)
class ArtworkRatingInternalController {

	private static final Logger log = LoggerFactory.getLogger(ArtworkRatingInternalController.class);

	/** 한 페이지 상한. 갤러리·내 작품 화면이 쓰는 크기보다 넉넉하다 */
	static final int MAX_LIMIT = 100;

	private final ArtworkRatingLookup ratings;
	private final MyArtworkQuery myArtworks;
	private final PromptUnlockLookup promptUnlocks;
	private final byte[] expectedKey;

	ArtworkRatingInternalController(
			ArtworkRatingLookup ratings,
			MyArtworkQuery myArtworks,
			PromptUnlockLookup promptUnlocks,
			@Value("${AICC_SERVICE_INTERNAL_KEY:}") String key
	) {
		this.ratings = ratings;
		this.myArtworks = myArtworks;
		this.promptUnlocks = promptUnlocks;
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
		return ApiResponse.of(new RatingResponse(
				ratings.findSummary(artworkId).orElse(null), ratings.hasAnyMatch(artworkId)));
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
		return ApiResponse.of(ratings.findRankEligible(styleTagId, hashtags == null ? List.of() : hashtags, cursor,
				limit));
	}

	@GetMapping("/internal/v1/evaluation/creators/{creatorId}/submitted-artworks")
	ApiResponse<MyArtworkQuery.Page> submitted(
			@PathVariable("creatorId") long creatorId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestParam(name = "styleId", required = false) Long styleId,
			@RequestParam(name = "filter") MyArtworkQuery.Filter filter,
			@RequestParam(name = "offset") int offset,
			@RequestParam(name = "limit") int limit
	) {
		requireKey(key);
		requireLimit(limit);
		if (offset < 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "offset must not be negative");
		}
		return ApiResponse.of(myArtworks.findSubmitted(creatorId, styleId, filter, offset, limit));
	}

	/** 이 사람이 이 작품의 판매 프롬프트를 샀는가. 서버에 기록된 열람권만 본다(체인을 타지 않는다) */
	@GetMapping("/internal/v1/prompt-unlocks/{artworkId}/buyers/{viewerId}")
	ApiResponse<UnlockResponse> unlocked(
			@PathVariable("artworkId") long artworkId,
			@PathVariable("viewerId") long viewerId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		requireKey(key);
		return ApiResponse.of(new UnlockResponse(promptUnlocks.unlocked(viewerId, artworkId)));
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

	/** @param hasAnyMatch 대표 스타일 변경 금지(D19) 판정용. summary 가 있어도 경기 0회면 false */
	record RatingResponse(RatingSummary summary, boolean hasAnyMatch) {
	}

	record UnlockResponse(boolean unlocked) {
	}
}
