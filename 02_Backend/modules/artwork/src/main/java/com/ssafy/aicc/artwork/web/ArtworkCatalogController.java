package com.ssafy.aicc.artwork.web;

import java.net.URI;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.service.ArtworkCatalogService;
import com.ssafy.aicc.artwork.web.dto.GalleryWorkResponse;
import com.ssafy.aicc.artwork.web.dto.StyleResponse;
import com.ssafy.aicc.artwork.web.dto.TagSuggestionResponse;
import com.ssafy.aicc.artwork.web.dto.WorkDetailResponse;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.api.CursorPageResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

@RestController
@RequestMapping("/api")
public class ArtworkCatalogController {

	private final ArtworkCatalogService artworkCatalogService;

	public ArtworkCatalogController(ArtworkCatalogService artworkCatalogService) {
		this.artworkCatalogService = artworkCatalogService;
	}

	@GetMapping("/styles")
	public ApiResponse<List<StyleResponse>> getStyles() {
		return ApiResponse.of(artworkCatalogService.getStyles());
	}

	@GetMapping("/tags/suggest")
	public ApiResponse<List<TagSuggestionResponse>> suggestTags(
			@RequestParam(name = "with", required = false) String withTags
	) {
		return ApiResponse.of(artworkCatalogService.suggestTags(withTags));
	}

	@GetMapping("/works")
	public ApiResponse<CursorPageResponse<GalleryWorkResponse>> getWorks(
			@RequestParam(name = "style", required = false) Long style,
			@RequestParam(name = "tags", required = false) String tags,
			@RequestParam(name = "sort", required = false) String sort,
			@RequestParam(name = "cursor", required = false) String cursor,
			@RequestParam(name = "limit", required = false) Integer limit
	) {
		return ApiResponse.of(artworkCatalogService.getWorks(style, tags, sort, cursor, limit));
	}

	@GetMapping("/works/{workId}")
	public ApiResponse<WorkDetailResponse> getWork(
			@PathVariable("workId") long workId,
			@AuthenticationPrincipal AuthenticatedPrincipal principal
	) {
		Long viewerId = principal == null ? null : principal.userId();
		return ApiResponse.of(artworkCatalogService.getWork(workId, viewerId));
	}

	@GetMapping("/works/{workId}/download")
	public ResponseEntity<Void> downloadWork(@PathVariable("workId") long workId) {
		return ResponseEntity.status(HttpStatus.FOUND)
				.location(URI.create(artworkCatalogService.getDownloadUrl(workId)))
				.build();
	}
}
