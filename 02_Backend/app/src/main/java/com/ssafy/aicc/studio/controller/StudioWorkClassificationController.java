package com.ssafy.aicc.studio.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.service.ArtworkAnalysisService;
import com.ssafy.aicc.artwork.web.dto.WorkAnalysisResponse;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 스튜디오에서 만든 그림의 분류 — {@code GET /api/studio/works/{workId}/classification}.
 *
 * <p><b>이게 없어서 생긴 일.</b> 스튜디오에서 만든 그림을 등록하려고 넘어가면 확인 화면이
 * 이 경로를 부르는데 서버에 없어서 404 였고, 화면은 「분류 결과를 가져오지 못했습니다」만
 * 띄우고 <b>등록 자체가 막혔다</b>({@code UploadReviewPage} 의 {@code fromStudio} 분기).
 *
 * <p><b>새로 계산하지 않는다.</b> {@code GET /api/works/{workId}/analysis} 가 이미 같은
 * {@link WorkAnalysisResponse.Classification} 을 만들고 있다. 여기서는 그 블록만 꺼내
 * 화면이 부르는 이름으로 내보낸다 — 두 곳에서 따로 만들면 한쪽만 고쳐졌을 때 화면이
 * 어느 쪽을 믿어야 할지 알 수 없다.
 *
 * <p><b>{@code StudioController} 에 넣지 않았다.</b> 경로 접두사가 같을 뿐 관심사가 다르고,
 * 무엇보다 그 파일은 여러 작업자가 동시에 고치고 있다. 컨트롤러를 나누면 같은 줄에서
 * 부딪히지 않는다 — 실제로 {@code /classify} 를 둘이 따로 만들어 매핑이 겹친 적이 있다.
 *
 * <p>분석이 아직 안 끝났으면 {@code primary} 가 null 로 온다. 화면은 그것을
 * 「AI 가 판단하지 못함」으로 읽고 사용자가 직접 고르게 한다 — <b>기다리게 하지 않는다.</b>
 */
@Tag(name = "Studio", description = "스튜디오 이미지 생성 API")
@RestController
public class StudioWorkClassificationController {

	private final ArtworkAnalysisService service;

	public StudioWorkClassificationController(ArtworkAnalysisService service) {
		this.service = service;
	}

	@Operation(summary = "생성한 그림의 분류 — 등록 확인 화면이 읽는다")
	@GetMapping("/api/studio/works/{workId}/classification")
	public ApiResponse<WorkAnalysisResponse.Classification> classification(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("workId") long workId
	) {
		// 남의 작품이면 서비스가 404 를 낸다. 존재 여부를 알려 줄 이유가 없다.
		return ApiResponse.of(service.get(principal.userId(), workId).classification());
	}
}
