package com.ssafy.aicc.admin.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.admin.dto.ReviewDecisionRequest;
import com.ssafy.aicc.admin.dto.ReviewItemResponse;
import com.ssafy.aicc.admin.dto.ReviewQueueResponse;
import com.ssafy.aicc.admin.service.AdminArtworkReviewService;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 관리자 작품 검수(SC-30).
 *
 * <p>인증은 {@code SecurityConfig} 가 {@code /api/admin/**} 에 {@code hasRole("ADMIN")} 으로
 * 이미 걸어 두었다. 여기서 다시 검사하지 않는다 — 두 군데서 정하면 한쪽만 고쳐질 때 열린다.
 */
@Tag(name = "Admin Review", description = "관리자 작품 검수 API")
@RestController
@RequestMapping("/api/admin/works")
public class AdminArtworkReviewController {

	private final AdminArtworkReviewService service;

	public AdminArtworkReviewController(AdminArtworkReviewService service) {
		this.service = service;
	}

	@Operation(summary = "검수 대기열 조회")
	@GetMapping
	public ApiResponse<ReviewQueueResponse> queue(
			@RequestParam(required = false) String tab
	) {
		return ApiResponse.of(service.queue(tab));
	}

	@Operation(summary = "작품 승인·반려")
	@PostMapping("/{workId}/decide")
	public ApiResponse<ReviewItemResponse> decide(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("workId") long workId,
			@Valid @RequestBody ReviewDecisionRequest request
	) {
		return ApiResponse.of(service.decide(principal.userId(), workId, request));
	}
}
