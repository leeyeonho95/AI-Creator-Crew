package com.ssafy.aicc.artwork.web;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PathVariable;

import com.ssafy.aicc.artwork.service.ArtworkUploadService;
import com.ssafy.aicc.artwork.web.dto.PrepareWorkUploadRequest;
import com.ssafy.aicc.artwork.web.dto.PrepareWorkUploadResponse;
import com.ssafy.aicc.artwork.web.dto.CompleteWorkUploadResponse;
import com.ssafy.aicc.common.api.ApiResponse;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/works")
public class ArtworkUploadController {

	private final ArtworkUploadService artworkUploadService;

	public ArtworkUploadController(ArtworkUploadService artworkUploadService) {
		this.artworkUploadService = artworkUploadService;
	}

	@PostMapping
	public ApiResponse<PrepareWorkUploadResponse> prepareUpload(
			@AuthenticationPrincipal(expression = "userId") Long userId,
			@Valid @RequestBody PrepareWorkUploadRequest request
	) {
		return ApiResponse.of(artworkUploadService.prepare(userId, request));
	}

	@PostMapping("/{workId}/upload-complete")
	public ApiResponse<CompleteWorkUploadResponse> completeUpload(
			@AuthenticationPrincipal(expression = "userId") Long userId,
			@PathVariable("workId") long workId
	) {
		return ApiResponse.of(artworkUploadService.complete(userId, workId));
	}
}
