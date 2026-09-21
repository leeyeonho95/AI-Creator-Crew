package com.ssafy.aicc.artwork.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.service.ArtworkAnalysisService;
import com.ssafy.aicc.artwork.web.dto.WorkAnalysisResponse;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

@RestController
@RequestMapping("/api/works/{workId}/analysis")
public class ArtworkAnalysisController {
	private final ArtworkAnalysisService service;

	public ArtworkAnalysisController(ArtworkAnalysisService service) {
		this.service = service;
	}

	@GetMapping
	public ApiResponse<WorkAnalysisResponse> get(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("workId") long workId) {
		return ApiResponse.of(service.get(principal.userId(), workId));
	}

	@PostMapping("/retry")
	public ResponseEntity<ApiResponse<WorkAnalysisResponse>> retry(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("workId") long workId) {
		return ResponseEntity.status(HttpStatus.ACCEPTED)
				.body(ApiResponse.of(service.retry(principal.userId(), workId)));
	}
}
