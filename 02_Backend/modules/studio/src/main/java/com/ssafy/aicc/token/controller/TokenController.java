package com.ssafy.aicc.token.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.studio.application.TokenBalanceQueryService;
import com.ssafy.aicc.token.dto.TokenBalanceResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 토큰 잔액(`api-specification.md` §4.7).
 *
 * <p><b>{@code GET /api/users/me} 에 얹지 않는다.</b> 그 경로는 모든 화면이 세션 판정에 쓰는데,
 * 여기에 체인을 물리면 RPC 가 흔들릴 때 전원이 로그아웃된다
 * (`docs/API_연결_계획.md` §2.3 의 결정). 잔액은 이 경로 하나로 뺀다.
 *
 * <p>RPC 장애는 503 이다. 「모른다」로 뭉개면 장애 동안 유료 게이트가 사라진다 —
 * 스튜디오가 이 값으로 만들기 버튼을 잠그기 때문이다.
 */
@Tag(name = "Tokens", description = "토큰 API")
@RestController
@RequestMapping("/api/tokens")
public class TokenController {

	private final TokenBalanceQueryService tokenBalanceQueryService;

	public TokenController(TokenBalanceQueryService tokenBalanceQueryService) {
		this.tokenBalanceQueryService = tokenBalanceQueryService;
	}

	@Operation(summary = "내 토큰 잔액")
	@GetMapping("/balance")
	public ApiResponse<TokenBalanceResponse> balance(
			@AuthenticationPrincipal AuthenticatedPrincipal principal
	) {
		return ApiResponse.of(TokenBalanceResponse.from(
				tokenBalanceQueryService.of(principal.userId())));
	}
}
