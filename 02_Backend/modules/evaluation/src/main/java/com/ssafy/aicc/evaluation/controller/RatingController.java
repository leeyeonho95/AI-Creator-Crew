package com.ssafy.aicc.evaluation.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.evaluation.application.RatingQueryService;
import com.ssafy.aicc.evaluation.dto.WorkRatingResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 작품 Rating 조회(api.md 3.1). 공개 endpoint이며 Security의 GET 공개 목록에는 커밋 6에서 먼저
 * 이 경로를 넣어 두었다. 기존 단일 segment 패턴은 두 segment를 매칭하지 않기 때문이다.
 */
@Tag(name = "Rating", description = "작품 Rating 조회 API")
@RestController
public class RatingController {

	private final RatingQueryService ratingQueryService;

	public RatingController(RatingQueryService ratingQueryService) {
		this.ratingQueryService = ratingQueryService;
	}

	@Operation(summary = "작품 Rating 조회")
	@GetMapping("/api/works/{workId}/rating")
	public ApiResponse<WorkRatingResponse> rating(@PathVariable long workId) {
		return ApiResponse.of(WorkRatingResponse.from(ratingQueryService.ofArtwork(workId)));
	}
}
