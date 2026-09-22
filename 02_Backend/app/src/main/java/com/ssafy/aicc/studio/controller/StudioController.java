package com.ssafy.aicc.studio.controller;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.web.dto.WorkAnalysisResponse;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.studio.service.StudioClassifyService;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.studio.application.StudioCreationQueryService;
import com.ssafy.aicc.studio.application.StudioCreationView;
import com.ssafy.aicc.studio.application.StudioGenerateCommand;
import com.ssafy.aicc.studio.application.StudioGenerateService;
import com.ssafy.aicc.studio.application.StudioJobQueryService;
import com.ssafy.aicc.studio.application.StudioModelQueryService;
import com.ssafy.aicc.studio.application.StudioSettleService;
import com.ssafy.aicc.studio.dto.StudioCreationResponse;
import com.ssafy.aicc.studio.dto.StudioGenerateRequest;
import com.ssafy.aicc.studio.dto.StudioGenerateResponse;
import com.ssafy.aicc.studio.dto.StudioJobResponse;
import com.ssafy.aicc.studio.dto.StudioModelResponse;
import com.ssafy.aicc.studio.dto.StudioSettleRequest;
import com.ssafy.aicc.studio.dto.StudioSettleResponse;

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
	private final StudioSettleService settleService;
	private final ObjectProvider<StudioClassifyService> classifyService;

	public StudioController(
			StudioModelQueryService modelQueryService,
			StudioGenerateService generateService,
			StudioJobQueryService jobQueryService,
			StudioCreationQueryService creationQueryService,
			StudioSettleService settleService,
			ObjectProvider<StudioClassifyService> classifyService
	) {
		this.creationQueryService = creationQueryService;
		this.modelQueryService = modelQueryService;
		this.generateService = generateService;
		this.jobQueryService = jobQueryService;
		this.settleService = settleService;
		this.classifyService = classifyService;
	}

	/**
	 * 출품 전 대표 화풍 미리보기.
	 *
	 * <p><b>아무것도 저장하지 않는다.</b> 확인 화면이 제목·프롬프트를 받는 동안 「이 그림은 이
	 * 화풍으로 보인다」를 적어 주기 위한 읽기 전용 경로다. 작품 행도 객체도 만들지 않으므로
	 * 등록 흐름({@code POST /api/works})과 섞이지 않는다.
	 *
	 * <p>파일을 그대로 받는다. 출품 전이라 아직 MinIO 객체가 없어 줄 주소가 없기 때문이다.
	 *
	 * <p>AI 를 끈 환경에서는 {@link ArtworkErrorCode#AI_ANALYSIS_UNAVAILABLE} 로 503 이다.
	 * 빈 응답을 주면 화면이 「AI 가 판단하지 못함」으로 읽어 사용자에게 직접 고르라고 하는데,
	 * 그건 판단에 실패한 것이지 기능이 꺼진 것이 아니다 — 둘을 구별해야 한다.
	 */
	@Operation(summary = "출품 전 대표 화풍 미리보기 — 저장하지 않는다")
	@PostMapping(value = "/classify", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ApiResponse<WorkAnalysisResponse.Classification> classify(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@RequestPart("file") MultipartFile file
	) {
		StudioClassifyService service = classifyService.getIfAvailable();
		if (service == null) throw new BusinessException(ArtworkErrorCode.AI_ANALYSIS_UNAVAILABLE);
		if (file.isEmpty()) throw new BusinessException(ArtworkErrorCode.INVALID_IMAGE);
		byte[] bytes;
		try {
			bytes = file.getBytes();
		} catch (java.io.IOException exception) {
			throw new BusinessException(ArtworkErrorCode.INVALID_IMAGE);
		}
		return ApiResponse.of(service.classify(bytes, file.getOriginalFilename(), file.getContentType()));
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
				request.resolution(),
				request.seed()))));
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

	/**
	 * 소각 트랜잭션을 보고받아 홀드를 소비로 확정한다(설계 문서 9절 8단계).
	 *
	 * <p><b>여기가 토큰이 실제로 줄어드는 지점이다.</b> 그 전까지 생성은 홀드만 잡고 있고
	 * 30분 뒤 리퍼가 푼다 — 이 경로가 없는 동안 생성은 사실상 공짜였다.
	 *
	 * <p>서버가 대신 태울 수 없다(CLAUDE.md 규칙 2). 사용자가 MetaMask 로
	 * {@code CrewToken.spend()} 를 서명하고 화면이 해시를 보고한다.
	 *
	 * <p><b>즉시 확정이 아닐 수 있다.</b> 영수증이 아직 없으면 {@code PENDING} 을 주고
	 * 화면은 낙관적으로 넘어간다. 3 컨펌을 요청 안에서 기다리면 사용자가 수십 초를 본다.
	 */
	@Operation(summary = "생성 정산 — 소각 트랜잭션 보고")
	@PostMapping("/jobs/{jobId}/settle")
	public ApiResponse<StudioSettleResponse> settle(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable String jobId,
			@Valid @RequestBody StudioSettleRequest request
	) {
		return ApiResponse.of(StudioSettleResponse.from(
				settleService.settle(principal.userId(), requestId(jobId), request.txHash())));
	}

	/** jobId 는 UUID 다. 아닌 값은 존재하지 않는 잡과 같게 다룬다 — 형식으로 탐색당하지 않는다. */
	private static java.util.UUID requestId(String jobId) {
		try {
			return java.util.UUID.fromString(jobId);
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
		}
	}
}
