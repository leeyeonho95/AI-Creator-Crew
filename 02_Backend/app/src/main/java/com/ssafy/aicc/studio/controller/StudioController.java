package com.ssafy.aicc.studio.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.studio.application.StudioCreationQueryService;
import com.ssafy.aicc.studio.application.StudioCreationView;
import com.ssafy.aicc.studio.application.StudioGenerateCommand;
import com.ssafy.aicc.studio.application.StudioGenerateService;
import com.ssafy.aicc.studio.application.StudioJobQueryService;
import com.ssafy.aicc.studio.application.StudioModelQueryService;
import com.ssafy.aicc.studio.dto.StudioCreationResponse;
import com.ssafy.aicc.studio.dto.StudioGenerateRequest;
import com.ssafy.aicc.studio.dto.StudioGenerateResponse;
import com.ssafy.aicc.studio.dto.StudioJobResponse;
import com.ssafy.aicc.studio.dto.StudioModelResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 스튜디오 이미지 생성 API(`docs/features/studio-image-generation.md`).
 *
 * <p>정산(`/jobs/{id}/settle`)은 아직 없다. 체인 연동이 선행이고, 그때까지 홀드는 잡힌 채로
 * 둔다 — 문서 9절 8단계다.
 */
@Tag(name = "Studio", description = "스튜디오 이미지 생성 API")
@RestController
@RequestMapping("/api/studio")
public class StudioController {

	private final StudioCreationQueryService creationQueryService;
	private final StudioModelQueryService modelQueryService;
	private final StudioGenerateService generateService;
	private final StudioJobQueryService jobQueryService;

	public StudioController(
			StudioModelQueryService modelQueryService,
			StudioGenerateService generateService,
			StudioJobQueryService jobQueryService,
			StudioCreationQueryService creationQueryService
	) {
		this.creationQueryService = creationQueryService;
		this.modelQueryService = modelQueryService;
		this.generateService = generateService;
		this.jobQueryService = jobQueryService;
	}

	@Operation(summary = "고를 수 있는 생성 모델 목록")
	@GetMapping("/models")
	public ApiResponse<List<StudioModelResponse>> models() {
		return ApiResponse.of(modelQueryService.activeModels().stream()
				.map(StudioModelResponse::from)
				.toList());
	}

	/**
	 * 토큰을 잡아두고 작업을 큐에 넣는다. 202다 — 그림은 아직 없다.
	 *
	 * <p>차감은 생성 뒤에 한다. 먼저 태우면 실패했을 때 돌려줄 방법이 없다(설계 문서 1절).
	 */
	@Operation(summary = "이미지 생성 요청 — 토큰 홀드 후 큐 발행")
	@PostMapping("/generate")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public ApiResponse<StudioGenerateResponse> generate(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@Valid @RequestBody StudioGenerateRequest request
	) {
		return ApiResponse.of(StudioGenerateResponse.from(generateService.generate(new StudioGenerateCommand(
				principal.userId(),
				request.modelId(),
				request.prompt(),
				request.negativeOrEmpty(),
				request.aspect(),
				request.resolution()))));
	}

	/** 2초 간격 폴링. 남의 잡은 404다 — 403이면 그 jobId가 존재한다는 사실이 새어 나간다. */
	/**
	 * 내가 만든 그림 목록.
	 *
	 * <p>응답이 <b>배열 하나</b>다. 다른 목록 API 의 커서 규약을 따르지 않는다 —
	 * 화면(`StudioCreationListSchema`)이 한 번에 받아 필터만 건다. 대신 서버가 상한을 건다.
	 *
	 * <p>없으면 빈 배열이다. 「아직 만든 것이 없다」는 정상 상태라 404 가 아니다.
	 */
	@Operation(summary = "내가 만든 그림 목록")
	@GetMapping("/creations")
	public ApiResponse<List<StudioCreationResponse>> creations(
			@AuthenticationPrincipal AuthenticatedPrincipal principal
	) {
		List<StudioCreationView> creations = creationQueryService.mine(principal.userId());
		return ApiResponse.of(creations.stream().map(StudioCreationResponse::from).toList());
	}

	@Operation(summary = "생성 진행 상황")
	@GetMapping("/jobs/{jobId}")
	public ApiResponse<StudioJobResponse> job(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable String jobId
	) {
		return ApiResponse.of(StudioJobResponse.from(jobQueryService.poll(principal.userId(), jobId)));
	}
}
