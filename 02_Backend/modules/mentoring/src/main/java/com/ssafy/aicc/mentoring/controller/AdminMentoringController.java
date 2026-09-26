package com.ssafy.aicc.mentoring.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.mentoring.service.MentoringChainFailureService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 멘토링 지급·반환 실패의 운영 목록·재처리(6단계 정책 9). 권한은 보안 설정이 본다({@code /api/admin/**} 는 ADMIN).
 */
@Tag(name = "Admin", description = "관리자 API")
@RestController
@RequestMapping("/api/admin/mentorings")
public class AdminMentoringController {

	private static final int MAX_REASON = 500;

	private final MentoringChainFailureService failures;

	public AdminMentoringController(MentoringChainFailureService failures) {
		this.failures = failures;
	}

	@Operation(summary = "체인에서 실패로 끝난 멘토링 지급·반환 목록")
	@GetMapping("/chain-failures")
	public ApiResponse<FailureList> list() {
		return ApiResponse.of(new FailureList(failures.failures()));
	}

	/**
	 * 체인 대조 뒤 미지급일 때만 같은 요청을 다시 연다. 결과는 REOPENED(다시 엶)·INVESTIGATE(체인이 미지급이 아님 — 바꾸지 않음,
	 * 조사 대상)·NOT_FAILED·NOT_FOUND 다. 누른 사람·사유·결과를 감사 기록에 남긴다.
	 */
	@Operation(summary = "멘토링 지급·반환 실패 재처리(체인 대조 먼저)")
	@PostMapping("/{threadId}/chain-failures/reprocess")
	public ApiResponse<MentoringChainFailureService.Reprocessed> reprocess(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("threadId") String threadId,
			@RequestBody(required = false) ReprocessRequest request
	) {
		long id;
		try {
			id = Long.parseLong(threadId);
		} catch (NumberFormatException invalid) {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND, "요청을 찾을 수 없습니다.");
		}
		if (request == null || request.reason() == null || request.reason().isBlank()
				|| request.reason().length() > MAX_REASON) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "재처리 사유를 500자 안으로 적어 주세요.");
		}
		return ApiResponse.of(failures.reprocess(id, principal.userId(), request.reason().strip()));
	}

	public record ReprocessRequest(String reason) {
	}

	public record FailureList(List<MentoringChainFailureService.Failure> items) {
	}
}
