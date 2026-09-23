package com.ssafy.aicc.identity.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.identity.application.SignupRewardTrigger;
import com.ssafy.aicc.identity.application.WalletLinkService;
import com.ssafy.aicc.identity.dto.LinkWalletRequest;
import com.ssafy.aicc.identity.token.TokenSubject;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 지갑 연결. {@code app} 과 Identity 서비스가 같은 컨트롤러를 쓴다.
 *
 * <p>같은 경로의 {@code GET /api/users/me/wallet}(토큰 내역)은 Blockchain·Evaluation 데이터를 조립하므로
 * {@code app} 에 남는다. Gateway 는 이 경로를 메서드로 나눠 보낸다({@code msa-identity-service.md} §7).
 */
@Tag(name = "Users", description = "사용자 API")
@RestController
@RequestMapping("/api/users")
public class WalletLinkController {

	private final WalletLinkService walletLinkService;
	private final SignupRewardTrigger signupReward;

	public WalletLinkController(WalletLinkService walletLinkService, SignupRewardTrigger signupReward) {
		this.walletLinkService = walletLinkService;
		this.signupReward = signupReward;
	}

	@Operation(summary = "내 지갑 연결")
	@PatchMapping("/me/wallet")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void linkWallet(
			@AuthenticationPrincipal TokenSubject subject,
			@Valid @RequestBody LinkWalletRequest request
	) {
		// 지갑 연결은 여기서 커밋된다. 보상 요청은 그 뒤다 — 보상 쪽 장애가 연결 결과를 뒤집지 않는다.
		String walletAddress = walletLinkService.link(subject.userId(), request.walletAddress());
		signupReward.walletLinked(subject.userId(), walletAddress);
	}
}
