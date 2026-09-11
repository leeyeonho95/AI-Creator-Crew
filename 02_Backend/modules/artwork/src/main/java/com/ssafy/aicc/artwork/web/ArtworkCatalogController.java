package com.ssafy.aicc.artwork.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.service.ArtworkCatalogService;
import com.ssafy.aicc.artwork.web.dto.StyleResponse;
import com.ssafy.aicc.artwork.web.dto.TagSuggestionResponse;
import com.ssafy.aicc.common.api.ApiResponse;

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
}
