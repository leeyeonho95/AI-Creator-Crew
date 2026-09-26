package com.ssafy.aicc.artwork.studio;

import java.time.Duration;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.generated.GeneratedArtworkSubmission;
import com.ssafy.aicc.artwork.generated.GeneratedArtworkSubmission.Command;
import com.ssafy.aicc.artwork.generated.GeneratedArtworkSubmission.Submitted;
import com.ssafy.aicc.artwork.service.ArtworkAnalysisService;
import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.artwork.service.DraftClassificationService;
import com.ssafy.aicc.artwork.web.dto.WorkAnalysisResponse;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 스튜디오 화면이 부르는 작품 경로 셋 — 출품 전 분류, 생성물 분류 조회, 출품(MSA 5단계, 결정 #28).
 *
 * <p>경로는 {@code /api/studio/**} 지만 세 경로 모두 작품을 읽거나 바꾸는 일이라 Artwork 가 답한다. Gateway 가 이
 * 세 경로만 artwork-service 로 보내고 나머지 {@code /api/studio/**} 는 studio-service 로 보낸다. Studio 가 이 일을
 * 내부 API 로 대신 부르면 multipart 를 한 번 더 나르고 Artwork 의 오류 코드를 옮겨 적어야 한다.
 *
 * <p>화면 계약은 옮기기 전과 같다(경로·요청·응답·오류 코드).
 */
@Tag(name = "Studio", description = "스튜디오 이미지 생성 API")
@RestController
public class StudioArtworkController {

	private final ObjectProvider<DraftClassificationService> classifyService;
	private final ArtworkAnalysisService analysisService;
	private final GeneratedArtworkSubmission submission;
	private final ArtworkImageUrlResolver imageUrls;
	private final Duration studioUrlTtl;

	public StudioArtworkController(
			ObjectProvider<DraftClassificationService> classifyService,
			ArtworkAnalysisService analysisService,
			GeneratedArtworkSubmission submission,
			ArtworkImageUrlResolver imageUrls,
			// 스튜디오 화면은 결과를 상태로 들고 있고 갱신 경로가 없다. 갤러리(10분)와 TTL 을 나눈다
			@Value("${aicc.storage.studio-presign-ttl:60m}") Duration studioUrlTtl
	) {
		this.classifyService = classifyService;
		this.analysisService = analysisService;
		this.submission = submission;
		this.imageUrls = imageUrls;
		this.studioUrlTtl = studioUrlTtl;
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
	@PostMapping(value = "/api/studio/classify", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ApiResponse<WorkAnalysisResponse.Classification> classify(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@RequestPart("file") MultipartFile file
	) {
		DraftClassificationService service = classifyService.getIfAvailable();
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

	/**
	 * 생성한 그림의 분류. 등록 확인 화면이 읽는다.
	 *
	 * <p><b>새로 계산하지 않는다.</b> {@code GET /api/works/{workId}/analysis} 가 이미 같은
	 * {@link WorkAnalysisResponse.Classification} 을 만들고 있다. 여기서는 그 블록만 꺼내
	 * 화면이 부르는 이름으로 내보낸다.
	 *
	 * <p>분석이 아직 안 끝났으면 {@code primary} 가 null 로 온다. 화면은 그것을
	 * 「AI 가 판단하지 못함」으로 읽고 사용자가 직접 고르게 한다 — <b>기다리게 하지 않는다.</b>
	 */
	@Operation(summary = "생성한 그림의 분류 — 등록 확인 화면이 읽는다")
	@GetMapping("/api/studio/works/{workId}/classification")
	public ApiResponse<WorkAnalysisResponse.Classification> classification(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("workId") long workId
	) {
		// 남의 작품이면 서비스가 404 를 낸다. 존재 여부를 알려 줄 이유가 없다.
		return ApiResponse.of(analysisService.get(principal.userId(), workId).classification());
	}

	/**
	 * 생성한 그림 출품 — 숨김을 풀어 갤러리에 공개한다. 작품·태그·메타데이터 변경은
	 * {@link GeneratedArtworkSubmission} 이 하고, 여기는 스튜디오 화면이 쓰는 응답(중간 크기 서명 URL)만 만든다.
	 *
	 * <p>본문 없이 눌러도 출품은 된다. <b>숨김을 푸는 것이 본질</b>이고 나머지는 부속이다.
	 */
	@Operation(summary = "생성한 그림 출품 — 갤러리에 공개한다")
	@PostMapping("/api/studio/works/{workId}/submit")
	public ApiResponse<StudioSubmitResponse> submit(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("workId") long workId,
			@Valid @RequestBody(required = false) StudioSubmitRequest request
	) {
		StudioSubmitRequest body = request == null
				? new StudioSubmitRequest(null, null, null, null, null, null, null, null)
				: request;
		Submitted submitted = submission.submit(principal.userId(), workId, new Command(
				body.title(), body.styleId(), body.description(), body.tags(), body.prompt(),
				body.model(), body.promptVisibility(), body.promptPrice()));
		return ApiResponse.of(new StudioSubmitResponse(
				String.valueOf(submitted.artworkId()),
				imageUrls.resolve(submitted.imageObjectKey(), studioUrlTtl),
				submitted.width(),
				submitted.height()));
	}
}
