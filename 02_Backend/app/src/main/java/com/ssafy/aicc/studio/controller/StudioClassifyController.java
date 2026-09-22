package com.ssafy.aicc.studio.controller;

import java.io.IOException;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.service.DraftClassificationService;
import com.ssafy.aicc.artwork.web.dto.WorkAnalysisResponse.Classification;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 등록 전 초안 분류 — `POST /api/studio/classify`(`docs/업로드_즉시분류_계획.md`).
 *
 * <p>올리기 화면에서 「올리기」를 누르면 이 경로가 불린다. 작품을 만들지 않고 화풍만 알려준다.
 * 결과는 다음 화면(등록 확인)이 대표 화풍을 적는 데 쓴다.
 *
 * <p><b>{@code StudioController} 에 넣지 않았다.</b> 경로 접두사가 같을 뿐 다른 관심사이고,
 * 무엇보다 그 파일을 다른 작업자가 동시에 고치고 있다. 컨트롤러를 나누면 같은 줄에서
 * 부딪히지 않는다 — Spring 은 여러 클래스가 같은 접두사를 쓰는 것을 개의치 않는다.
 *
 * <p>인증은 {@code SecurityConfig} 의 {@code /api/**} 기본 규칙이 건다. 로그인 없이 GPU 를
 * 태울 수 있으면 안 된다.
 */
@Tag(name = "Studio", description = "스튜디오 이미지 생성 API")
@RestController
public class StudioClassifyController {

	/**
	 * 받을 수 있는 최대 크기. <b>등록 경로와 같은 10MB 다</b>
	 * ({@link ArtworkErrorCode#FILE_TOO_LARGE}).
	 *
	 * <p>여기만 넉넉하게 두면 분류는 통과한 그림이 등록에서 거절된다 — 사용자는 같은 파일로
	 * 두 번 다른 답을 듣는다. 둘을 붙여 둔다.
	 */
	private static final long MAX_BYTES = 10L * 1024 * 1024;

	private final DraftClassificationService service;

	public StudioClassifyController(DraftClassificationService service) {
		this.service = service;
	}

	@Operation(summary = "등록 전 초안 분류",
			description = "올린 이미지의 화풍·주제·분위기를 돌려준다. 작품을 만들지 않는다.")
	@PostMapping(value = "/api/studio/classify", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ApiResponse<Classification> classify(@RequestParam("file") MultipartFile file) {
		if (file == null || file.isEmpty()) {
			throw new BusinessException(ArtworkErrorCode.INVALID_IMAGE, "이미지를 올려주세요.");
		}
		if (file.getSize() > MAX_BYTES) {
			throw new BusinessException(ArtworkErrorCode.FILE_TOO_LARGE);
		}
		byte[] bytes;
		try {
			bytes = file.getBytes();
		} catch (IOException exception) {
			// 전송이 끊긴 것이다. 되돌릴 것이 없으므로 그대로 알린다.
			throw new BusinessException(ArtworkErrorCode.INVALID_IMAGE, "이미지를 읽지 못했습니다.");
		}
		return ApiResponse.of(service.classify(bytes, file.getOriginalFilename()));
	}
}
