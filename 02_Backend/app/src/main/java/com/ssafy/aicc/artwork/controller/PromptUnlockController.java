package com.ssafy.aicc.artwork.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.service.PromptUnlockService;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

/**
 * 프롬프트 열람권을 샀다고 서버에 알린다.
 *
 * <p><b>구매 자체는 여기를 안 거친다.</b> 사용자가 컨트랙트를 직접 부르고 토큰이 창작자에게
 * 바로 간다. 이 경로는 그 사실을 서버 장부에 남기는 자리다 — 그래야 본문을 내려줄 수 있고
 * 토큰 내역에도 뜬다.
 *
 * <p>영수증({@code txHash})은 참고용이다. 샀는지는 체인의 {@code hasAccess} 가 판정한다.
 */
@RestController
@RequestMapping("/api/works")
public class PromptUnlockController {

	private final PromptUnlockService promptUnlockService;

	public PromptUnlockController(PromptUnlockService promptUnlockService) {
		this.promptUnlockService = promptUnlockService;
	}

	public record UnlockRequest(String txHash) {
	}

	@PostMapping("/{workId}/prompt-unlock")
	public ApiResponse<Void> recordUnlock(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("workId") long workId,
			@RequestBody(required = false) UnlockRequest request
	) {
		promptUnlockService.record(principal.userId(), workId,
				request == null ? null : request.txHash());
		return ApiResponse.of(null);
	}
}
