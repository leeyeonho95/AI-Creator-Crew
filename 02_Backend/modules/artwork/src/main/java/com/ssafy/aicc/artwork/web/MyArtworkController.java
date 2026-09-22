package com.ssafy.aicc.artwork.web;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.service.MyArtworkService;
import com.ssafy.aicc.artwork.web.dto.ChangeMyArtworkVisibilityRequest;
import com.ssafy.aicc.artwork.web.dto.MyArtworkListResponse;
import com.ssafy.aicc.artwork.web.dto.MyArtworkUpdateResponse;
import com.ssafy.aicc.artwork.web.dto.MyArtworkVisibilityResponse;
import com.ssafy.aicc.artwork.web.dto.UpdateMyArtworkRequest;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

import jakarta.validation.Valid;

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

	/**
	 * 출품한 작품의 메타데이터 수정. WRK-08 해시태그 · WRK-09 설명 · WRK-13 프롬프트 공개 범위
	 *
	 * <p>경로를 {@code /api/works/{workId}} 가 아니라 이 아래 둔다. 소유자만 부르는 요청이라
	 * {@code hidden} 과 같은 판정을 쓰고, {@code /api/works/*} 는 GET 이 permitAll 인 공개
	 * 구역이라 거기에 소유자 전용 쓰기를 섞으면 보안 설정을 메서드별로 갈라야 한다.
	 */
	@PatchMapping("/{workId}")
	public ApiResponse<MyArtworkUpdateResponse> updateWork(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("workId") long artworkId,
			@Valid @RequestBody UpdateMyArtworkRequest request
	) {
		return ApiResponse.of(myArtworkService.updateWork(principal.userId(), artworkId, request));
	}

	@PostMapping("/{workId}/hidden")
	public ApiResponse<MyArtworkVisibilityResponse> changeHidden(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("workId") long artworkId,
			@Valid @RequestBody ChangeMyArtworkVisibilityRequest request
	) {
		return ApiResponse.of(myArtworkService.changeHidden(
				principal.userId(), artworkId, request.isHidden()));
	}
}
