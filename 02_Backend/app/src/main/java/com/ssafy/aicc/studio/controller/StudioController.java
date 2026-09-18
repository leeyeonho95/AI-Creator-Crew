package com.ssafy.aicc.studio.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.studio.application.StudioModelQueryService;
import com.ssafy.aicc.studio.dto.StudioModelResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 스튜디오 이미지 생성 API(`docs/features/studio-image-generation.md`).
 *
 * <p>지금은 모델 목록만 있다. 생성·폴링·정산(`/generate`, `/jobs/{id}`, `/jobs/{id}/settle`)은
 * 큐 연동(`spring-boot-starter-amqp`)과 체인이 붙은 뒤에 추가한다 — 문서 9절의 순서다.
 */
@Tag(name = "Studio", description = "스튜디오 이미지 생성 API")
@RestController
@RequestMapping("/api/studio")
public class StudioController {

	private final StudioModelQueryService modelQueryService;

	public StudioController(StudioModelQueryService modelQueryService) {
		this.modelQueryService = modelQueryService;
	}

	@Operation(summary = "고를 수 있는 생성 모델 목록")
	@GetMapping("/models")
	public ApiResponse<List<StudioModelResponse>> models() {
		return ApiResponse.of(modelQueryService.activeModels().stream()
				.map(StudioModelResponse::from)
				.toList());
	}
}
