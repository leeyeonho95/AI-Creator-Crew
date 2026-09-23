package com.ssafy.aicc.studio.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.studio.dto.StudioSubmitRequest;
import com.ssafy.aicc.studio.dto.StudioSubmitResponse;
import com.ssafy.aicc.studio.service.StudioSubmitService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 스튜디오 출품 — {@code POST /api/studio/works/{workId}/submit}.
 *
 * <p><b>이게 없어서 생긴 일.</b> 확인 화면의 등록 버튼이 이 경로를 부르는데 서버에 없어서
 * 404 였다. 그림은 만들어졌고 태그도 붙었는데 <b>출품만 안 됐다.</b>
 *
 * <p><b>{@code StudioController} 에 넣지 않았다.</b> 여러 작업자가 동시에 고치는 파일이고,
 * 실제로 {@code /classify} 를 둘이 따로 만들어 매핑이 겹쳐 서버가 못 뜬 적이 있다.
 */
@Tag(name = "Studio", description = "스튜디오 이미지 생성 API")
@RestController
public class StudioSubmitController {

	private final StudioSubmitService service;

	public StudioSubmitController(StudioSubmitService service) {
		this.service = service;
	}

	@Operation(summary = "생성한 그림 출품 — 갤러리에 공개한다")
	@PostMapping("/api/studio/works/{workId}/submit")
	public ApiResponse<StudioSubmitResponse> submit(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("workId") long workId,
			@Valid @RequestBody(required = false) StudioSubmitRequest request
	) {
		// 본문 없이 눌러도 출품은 된다. **숨김을 푸는 것이 본질**이고 나머지는 부속이다.
		return ApiResponse.of(service.submit(principal.userId(), workId,
				request == null
						? new StudioSubmitRequest(null, null, null, null, null, null, null, null)
						: request));
	}
}
