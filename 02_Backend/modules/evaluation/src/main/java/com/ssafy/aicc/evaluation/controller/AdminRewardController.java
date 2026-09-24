package com.ssafy.aicc.evaluation.controller;

import java.util.Locale;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.evaluation.adapter.RewardDispatchLedger.Kind;
import com.ssafy.aicc.evaluation.adapter.RewardRecoveryService;
import com.ssafy.aicc.evaluation.adapter.RewardRecoveryService.FailedPage;
import com.ssafy.aicc.evaluation.adapter.RewardRecoveryService.RetryResult;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 관리자 보상 재처리(결정 #33). 권한은 보안 설정이 본다({@code /api/admin/**} 는 ADMIN).
 *
 * <p>{@code kind} 는 {@code session}(투표)·{@code game}(안목 게임)이다.
 */
@Tag(name = "Admin", description = "관리자 API")
@RestController
@RequestMapping("/api/admin/rewards")
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
public class AdminRewardController {

	private static final int MAX_SIZE = 100;

	private static final java.util.Set<String> STATUSES = java.util.Set.of(
			"PENDING", "DELIVERED", "WITHHELD_SANCTION", "WALLET_NOT_LINKED", "INACTIVE_MEMBER", "FAILED");

	private final RewardRecoveryService recovery;

	public AdminRewardController(RewardRecoveryService recovery) {
		this.recovery = recovery;
	}

	@Operation(summary = "재전송 한도를 넘거나 영구 거절된 보상 청구 목록")
	@GetMapping("/failed")
	public ApiResponse<FailedPage> failed(
			@RequestParam(name = "kind") String kind,
			@RequestParam(name = "page", defaultValue = "1") int page,
			@RequestParam(name = "size", defaultValue = "20") int size
	) {
		return claims(kind, "FAILED", page, size);
	}

	/**
	 * 상태별 보상 청구 목록. 제재 보류(WITHHELD_SANCTION)·지갑 없음·비활성·전송 성공(DELIVERED)·보내는 중(PENDING)을 구별해
	 * 본다(결정 #33).
	 */
	@Operation(summary = "상태별 보상 청구 목록")
	@GetMapping
	public ApiResponse<FailedPage> claims(
			@RequestParam(name = "kind") String kind,
			@RequestParam(name = "status", defaultValue = "FAILED") String status,
			@RequestParam(name = "page", defaultValue = "1") int page,
			@RequestParam(name = "size", defaultValue = "20") int size
	) {
		if (page < 1 || size < 1 || size > MAX_SIZE) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "page 는 1 이상, size 는 1~100 입니다.");
		}
		if (!STATUSES.contains(status)) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "알 수 없는 청구 상태입니다.");
		}
		return ApiResponse.of(recovery.claims(parse(kind), status, page, size));
	}

	@Operation(summary = "실패한 보상 청구를 같은 청구 번호로 다시 보낸다")
	@PostMapping("/{kind}/{claimId}/retry")
	public ApiResponse<RetryResult> retry(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("kind") String kind,
			@PathVariable("claimId") long claimId
	) {
		return ApiResponse.of(recovery.retry(parse(kind), claimId, principal.userId()));
	}

	private static Kind parse(String kind) {
		return switch (kind == null ? "" : kind.toLowerCase(Locale.ROOT)) {
			case "session" -> Kind.SESSION;
			case "game" -> Kind.GAME;
			default -> throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "kind 는 session 또는 game 입니다.");
		};
	}
}
