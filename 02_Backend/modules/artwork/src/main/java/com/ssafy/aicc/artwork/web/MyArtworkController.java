package com.ssafy.aicc.artwork.web;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.service.MyArtworkService;
import com.ssafy.aicc.artwork.web.dto.MyArtworkListResponse;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

@RestController
@RequestMapping("/api/users/me/works")
public class MyArtworkController {

	private final MyArtworkService myArtworkService;

	public MyArtworkController(MyArtworkService myArtworkService) {
		this.myArtworkService = myArtworkService;
	}

	@GetMapping
	public ApiResponse<MyArtworkListResponse> getWorks(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@RequestParam(required = false) String tab,
			@RequestParam(required = false) Integer page,
			@RequestParam(required = false) Integer size,
			@RequestParam(required = false) String filter,
			@RequestParam(name = "style", required = false) Long styleId
	) {
		return ApiResponse.of(myArtworkService.getWorks(
				principal.userId(), tab, page, size, filter, styleId));
	}
}
