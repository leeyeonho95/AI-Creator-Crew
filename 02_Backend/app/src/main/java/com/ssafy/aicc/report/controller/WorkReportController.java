package com.ssafy.aicc.report.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.report.dto.WorkReportResponse;
import com.ssafy.aicc.report.service.WorkReportService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 작품 성적 리포트(SC-14).
 *
 * <p><b>내 작품만 본다.</b> 남의 작품이 어떤 그림에 지는지는 그 사람 것이다. 그래서
 * {@code /users/me/works} 아래에 둔다 — 공개 작품 상세({@code /works/{id}})와 다른 자리다.
 *
 * <p>경로 변수 이름을 반드시 적는다. 생략하면 {@code -parameters} 로 컴파일된 모듈에서만
 * 동작한다.
 */
@Tag(name = "Artwork", description = "작품 성적 리포트 API")
@RestController
@RequestMapping("/api/users/me/works")
public class WorkReportController {

	private final WorkReportService reportService;

	public WorkReportController(WorkReportService reportService) {
		this.reportService = reportService;
	}

	@Operation(summary = "작품 성적 리포트")
	@GetMapping("/{workId}/report")
	public ApiResponse<WorkReportResponse> report(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("workId") String workId
	) {
		return ApiResponse.of(reportService.of(principal.userId(), parse(workId)));
	}

	/** 숫자가 아니면 404 다. 400 을 주면 「번호 형식은 맞다」가 새어 나간다 */
	private static long parse(String value) {
		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND, "작품을 찾을 수 없습니다.");
		}
	}
}
