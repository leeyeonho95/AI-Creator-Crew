package com.ssafy.aicc.blockchain.api;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.blockchain.application.AccruedRewardResult;
import com.ssafy.aicc.blockchain.application.AccruedRewardService;
import com.ssafy.aicc.blockchain.application.AccruedRewardSubmissionService;
import com.ssafy.aicc.blockchain.application.BlockchainIdempotencyConflictException;
import com.ssafy.aicc.blockchain.application.BlockchainSubmissionStateException;
import com.ssafy.aicc.blockchain.application.GameRewardResult;
import com.ssafy.aicc.blockchain.application.GameRewardService;
import com.ssafy.aicc.blockchain.application.GameRewardSubmissionService;
import com.ssafy.aicc.blockchain.application.SessionRewardResult;
import com.ssafy.aicc.blockchain.application.SessionRewardService;
import com.ssafy.aicc.blockchain.application.SessionRewardSubmissionService;
import com.ssafy.aicc.blockchain.application.SpentEventDecoder;
import com.ssafy.aicc.blockchain.application.MentoringChainReprocessService;
import com.ssafy.aicc.blockchain.application.MentoringRequestedEventDecoder;
import com.ssafy.aicc.blockchain.application.MentoringReleaseCommand;
import com.ssafy.aicc.blockchain.application.MentoringReleaseResult;
import com.ssafy.aicc.blockchain.application.MentoringReleaseService;
import com.ssafy.aicc.blockchain.application.MentoringReleaseSubmissionService;
import com.ssafy.aicc.blockchain.application.MentoringRefundCommand;
import com.ssafy.aicc.blockchain.application.MentoringRefundService;
import com.ssafy.aicc.blockchain.application.MentoringRefundSubmissionService;
import com.ssafy.aicc.blockchain.application.WorkRegistrationCommand;
import com.ssafy.aicc.blockchain.application.WorkRegistrationResult;
import com.ssafy.aicc.blockchain.application.WorkRegistrationService;
import com.ssafy.aicc.blockchain.application.WorkRegistrationStatus;
import com.ssafy.aicc.blockchain.application.WorkRegistrationStatusService;
import com.ssafy.aicc.blockchain.application.WorkRegistrationSubmissionService;
import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.client.ChainRpcException;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@RestController
@RequestMapping("/internal/v1")
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
class BlockchainInternalController {
	private final AccruedRewardService accruedRewards;
	private final AccruedRewardSubmissionService accruedSubmissions;
	private final SessionRewardService sessionRewards;
	private final SessionRewardSubmissionService sessionSubmissions;
	private final GameRewardService gameRewards;
	private final GameRewardSubmissionService gameSubmissions;
	private final WorkRegistrationService workRegistrations;
	private final WorkRegistrationStatusService workRegistrationStatuses;
	private final ObjectProvider<WorkRegistrationSubmissionService> workSubmissions;
	private final BlockchainRequestQuery requestQuery;
	private final ChainRpcClient chainRpc;
	private final BlockchainProperties blockchainProperties;
	private final SpentEventDecoder spentEventDecoder;
	private final MentoringRequestedEventDecoder mentoringEventDecoder;
	private final MentoringReleaseService mentoringReleases;
	private final ObjectProvider<MentoringReleaseSubmissionService> mentoringReleaseSubmissions;
	private final MentoringRefundService mentoringRefunds;
	private final ObjectProvider<MentoringRefundSubmissionService> mentoringRefundSubmissions;
	private final MentoringChainReprocessService mentoringReprocess;

	BlockchainInternalController(
			AccruedRewardService accruedRewards,
			AccruedRewardSubmissionService accruedSubmissions,
			SessionRewardService sessionRewards,
			SessionRewardSubmissionService sessionSubmissions,
			GameRewardService gameRewards,
			GameRewardSubmissionService gameSubmissions,
			WorkRegistrationService workRegistrations,
			WorkRegistrationStatusService workRegistrationStatuses,
			ObjectProvider<WorkRegistrationSubmissionService> workSubmissions,
			BlockchainRequestQuery requestQuery,
			ChainRpcClient chainRpc,
			BlockchainProperties blockchainProperties,
			SpentEventDecoder spentEventDecoder,
			MentoringRequestedEventDecoder mentoringEventDecoder,
			MentoringReleaseService mentoringReleases,
			ObjectProvider<MentoringReleaseSubmissionService> mentoringReleaseSubmissions,
			MentoringRefundService mentoringRefunds,
			ObjectProvider<MentoringRefundSubmissionService> mentoringRefundSubmissions,
			MentoringChainReprocessService mentoringReprocess
	) {
		this.accruedRewards = accruedRewards;
		this.accruedSubmissions = accruedSubmissions;
		this.sessionRewards = sessionRewards;
		this.sessionSubmissions = sessionSubmissions;
		this.gameRewards = gameRewards;
		this.gameSubmissions = gameSubmissions;
		this.workRegistrations = workRegistrations;
		this.workRegistrationStatuses = workRegistrationStatuses;
		this.workSubmissions = workSubmissions;
		this.requestQuery = requestQuery;
		this.chainRpc = chainRpc;
		this.blockchainProperties = blockchainProperties;
		this.spentEventDecoder = spentEventDecoder;
		this.mentoringEventDecoder = mentoringEventDecoder;
		this.mentoringReleases = mentoringReleases;
		this.mentoringReleaseSubmissions = mentoringReleaseSubmissions;
		this.mentoringRefunds = mentoringRefunds;
		this.mentoringRefundSubmissions = mentoringRefundSubmissions;
		this.mentoringReprocess = mentoringReprocess;
	}

	@PostMapping("/rewards/signup")
	ResponseEntity<ApiResponse<BlockchainRequestResponse>> signup(@RequestBody SignupRewardRequest body) {
		try {
			AccruedRewardResult result = accruedRewards.requestSignupReward(body.userId(), body.walletAddress());
			if (result.status() == BlockchainRequestStatus.REQUESTED) {
				try {
					accruedSubmissions.submit(result.requestId());
				} catch (BlockchainSubmissionStateException concurrentSubmission) {
					// Another caller owns submission; report its current persisted state.
				}
			}
			return response(result.requestId(), result.created());
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, exception.getMessage());
		} catch (BlockchainIdempotencyConflictException exception) {
			throw new BusinessException(BlockchainInternalErrorCode.IDEMPOTENCY_CONFLICT);
		}
	}

	@PostMapping("/rewards/sessions")
	ResponseEntity<ApiResponse<BlockchainRequestResponse>> session(@RequestBody SessionRewardRequest body) {
		if (body.userId() == null || body.userId() <= 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "userId must be greater than zero");
		}
		try {
			SessionRewardResult result = sessionRewards.request(
					body.claimId(), body.walletAddress(), body.completedPairs());
			if (result.status() == BlockchainRequestStatus.REQUESTED) {
				try {
					sessionSubmissions.submit(result.requestId());
				} catch (BlockchainSubmissionStateException concurrentSubmission) {
					// The status query below reflects the request being handled elsewhere.
				}
			}
			return response(result.requestId(), result.created());
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, exception.getMessage());
		} catch (BlockchainIdempotencyConflictException exception) {
			throw new BusinessException(BlockchainInternalErrorCode.IDEMPOTENCY_CONFLICT);
		}
	}

	@PostMapping("/work-registrations")
	ResponseEntity<ApiResponse<BlockchainRequestResponse>> workRegistration(
			@RequestBody WorkRegistrationRequest body
	) {
		if (workSubmissions.getIfAvailable() == null) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"작품 온체인 등록이 활성화되지 않았습니다.");
		}
		try {
			WorkRegistrationResult result = workRegistrations.request(new WorkRegistrationCommand(
					body.artworkId(), body.styleId(), body.contentHash(), body.metadataHash(),
					body.origin(), body.creatorAddress(), body.metadataUri()));
			// The existing WorkRegistrationSubmissionWorker submits this request asynchronously.
			return response(result.requestId(), result.created());
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, exception.getMessage());
		} catch (BlockchainIdempotencyConflictException exception) {
			throw new BusinessException(BlockchainInternalErrorCode.IDEMPOTENCY_CONFLICT);
		}
	}

	@PostMapping("/rewards/games")
	ResponseEntity<ApiResponse<BlockchainRequestResponse>> game(@RequestBody GameRewardRequest body) {
		if (body.userId() == null || body.userId() <= 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "userId must be greater than zero");
		}
		try {
			GameRewardResult result = gameRewards.request(
					body.claimId(), body.walletAddress(), body.amountTokens());
			if (result.status() == BlockchainRequestStatus.REQUESTED) {
				try {
					gameSubmissions.submit(result.requestId());
				} catch (BlockchainSubmissionStateException concurrentSubmission) {
					// Another caller is submitting this same claim.
				}
			}
			return response(result.requestId(), result.created());
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, exception.getMessage());
		} catch (BlockchainIdempotencyConflictException exception) {
			throw new BusinessException(BlockchainInternalErrorCode.IDEMPOTENCY_CONFLICT);
		}
	}

	@GetMapping("/requests/{requestId}")
	ApiResponse<BlockchainRequestResponse> status(@PathVariable String requestId) {
		return ApiResponse.of(requestQuery.find(requestId, false));
	}

	@PostMapping("/requests/confirmed-tx-hashes:batch-get")
	ApiResponse<Map<String, String>> confirmedRewardHashes(@RequestBody RewardHashLookup body) {
		return ApiResponse.of(requestQuery.confirmedRewardHashes(body == null ? null : body.requestIds()));
	}

	@PostMapping("/mentorings/releases")
	ResponseEntity<ApiResponse<BlockchainRequestResponse>> mentoringRelease(
			@RequestBody MentoringReleaseRequest body
	) {
		if (mentoringReleaseSubmissions.getIfAvailable() == null) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"멘토링 지급 제출이 활성화되지 않았습니다.");
		}
		try {
			MentoringReleaseResult result = mentoringReleases.request(
					new MentoringReleaseCommand(body.threadId(), body.escrowRequestId()));
			// Persist first; the worker submits it after this transaction commits.
			return response(result.requestId(), result.created());
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, exception.getMessage());
		} catch (BlockchainIdempotencyConflictException exception) {
			throw new BusinessException(BlockchainInternalErrorCode.IDEMPOTENCY_CONFLICT);
		}
	}

	@PostMapping("/mentorings/refunds")
	ResponseEntity<ApiResponse<BlockchainRequestResponse>> mentoringRefund(
			@RequestBody MentoringRefundRequest body
	) {
		if (mentoringRefundSubmissions.getIfAvailable() == null) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"멘토링 반환 제출이 활성화되지 않았습니다.");
		}
		try {
			MentoringReleaseResult result = mentoringRefunds.request(
					new MentoringRefundCommand(body.threadId(), body.escrowRequestId()));
			return response(result.requestId(), result.created());
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, exception.getMessage());
		} catch (BlockchainIdempotencyConflictException exception) {
			throw new BusinessException(BlockchainInternalErrorCode.IDEMPOTENCY_CONFLICT);
		}
	}

	/**
	 * 멘토링 지급·반환의 운영 재처리(6단계 정책 9). {@code REJECTED}·{@code VOIDED} 로 끝난 요청을 체인에서 에스크로가 아직
	 * 잠겨 있는지 먼저 확인하고, 그때만 같은 요청을 다시 연다(새 시도로 제출된다). 체인이 미지급이 아니면 바꾸지 않고
	 * {@code INVESTIGATE} 를 준다. 체인을 읽지 못하면 503 이고 아무것도 바꾸지 않는다. 운영자는 부른 쪽(mentoring-service)이 감사
	 * 기록에 남긴다.
	 */
	@PostMapping("/mentorings/{kind}/{escrowRequestId}/reprocess")
	ApiResponse<MentoringChainReprocessService.Result> mentoringReprocess(
			@PathVariable String kind,
			@PathVariable long escrowRequestId,
			@RequestBody(required = false) ReprocessRequest body
	) {
		MentoringChainReprocessService.Kind parsed = switch (kind) {
			case "releases" -> MentoringChainReprocessService.Kind.RELEASE;
			case "refunds" -> MentoringChainReprocessService.Kind.REFUND;
			default -> throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "kind must be releases or refunds");
		};
		if (escrowRequestId <= 0 || body == null || body.operator() == null || body.operator().isBlank()
				|| body.operator().length() > 100) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid mentoring reprocess request");
		}
		try {
			return ApiResponse.of(mentoringReprocess.reprocess(parsed, escrowRequestId, body.operator()));
		} catch (ChainRpcException | IllegalStateException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 체인의 에스크로 상태를 확인할 수 없습니다.");
		}
	}

	record ReprocessRequest(String operator) {
	}

	@GetMapping("/work-registrations/{artworkId}")
	ApiResponse<WorkRegistrationStatus> workRegistrationStatus(@PathVariable long artworkId) {
		return ApiResponse.of(workRegistrationStatuses.find(artworkId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND)));
	}

	@GetMapping("/wallets/{walletAddress}/token-balance")
	ApiResponse<TokenBalanceResponse> tokenBalance(@PathVariable String walletAddress) {
		if (walletAddress == null || !walletAddress.matches("^0x[0-9a-fA-F]{40}$")) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
					"walletAddress must be a 20-byte hex address");
		}
		String tokenAddress = blockchainProperties.contracts().crewTokenAddress();
		if (tokenAddress == null || tokenAddress.isBlank()) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"CrewToken 컨트랙트 주소가 설정되지 않았습니다.");
		}
		try {
			BigInteger amount = chainRpc.tokenBalanceOf(tokenAddress, walletAddress);
			long blockNumber = chainRpc.getLatestBlockNumber();
			return ApiResponse.of(new TokenBalanceResponse(
					walletAddress, amount.toString(), 18, "CREW", Long.toString(blockNumber)));
		} catch (ChainRpcException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"토큰 잔액을 확인할 수 없습니다.");
		}
	}

	private record TokenBalanceResponse(
			String walletAddress, String amountRaw, int decimals, String symbol, String blockNumber
	) {
	}

	@GetMapping("/prompt-unlocks/{artworkId}/access")
	ApiResponse<PromptAccessResponse> promptAccess(
			@PathVariable long artworkId,
			@RequestParam String buyerAddress
	) {
		if (artworkId <= 0 || buyerAddress == null || !buyerAddress.matches("^0x[0-9a-fA-F]{40}$")) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
					"Invalid prompt access request");
		}
		String unlockAddress = blockchainProperties.contracts().paidUnlockAddress();
		if (unlockAddress == null || unlockAddress.isBlank()) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"PaidUnlock 컨트랙트 주소가 설정되지 않았습니다.");
		}
		try {
			return ApiResponse.of(new PromptAccessResponse(
					chainRpc.promptHasAccess(unlockAddress, artworkId, buyerAddress)));
		} catch (ChainRpcException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 구매를 확인할 수 없습니다.");
		}
	}

	private record PromptAccessResponse(boolean hasAccess) {
	}

	@GetMapping("/receipts/{txHash}/studio-burn")
	ApiResponse<StudioBurnResponse> studioBurn(
			@PathVariable String txHash,
			@RequestParam String walletAddress,
			@RequestParam int amountTokens
	) {
		if (txHash == null || !txHash.matches("^0x[0-9a-fA-F]{64}$")
				|| walletAddress == null || !walletAddress.matches("^0x[0-9a-fA-F]{40}$")
				|| amountTokens <= 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
					"Invalid studio burn verification request");
		}
		String tokenAddress = blockchainProperties.contracts().crewTokenAddress();
		if (tokenAddress == null || tokenAddress.isBlank()) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"CrewToken 컨트랙트 주소가 설정되지 않았습니다.");
		}
		try {
			Optional<RpcTransactionReceipt> receipt = chainRpc.getTransactionReceipt(txHash);
			if (receipt.isEmpty()) return ApiResponse.of(new StudioBurnResponse("PENDING"));
			if (!spentEventDecoder.isStudioGenerateBurn(
					receipt.get(), tokenAddress, walletAddress, amountTokens)) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
						"결제 영수증을 확인하지 못했습니다.");
			}
			return ApiResponse.of(new StudioBurnResponse("CONFIRMED"));
		} catch (ChainRpcException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 결제를 확인할 수 없습니다.");
		}
	}

	private record StudioBurnResponse(String status) {
	}

	@GetMapping("/receipts/{txHash}/mentoring-escrow")
	ApiResponse<MentoringEscrowResponse> mentoringEscrow(
			@PathVariable String txHash,
			@RequestParam String menteeAddress,
			@RequestParam String mentorAddress
	) {
		if (txHash == null || !txHash.matches("^0x[0-9a-fA-F]{64}$")
				|| menteeAddress == null || !menteeAddress.matches("^0x[0-9a-fA-F]{40}$")
				|| mentorAddress == null || !mentorAddress.matches("^0x[0-9a-fA-F]{40}$")) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
					"Invalid mentoring escrow verification request");
		}
		String escrowAddress = blockchainProperties.contracts().mentoringEscrowAddress();
		if (escrowAddress == null || escrowAddress.isBlank()) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"MentoringEscrow 컨트랙트 주소가 설정되지 않았습니다.");
		}
		try {
			Optional<RpcTransactionReceipt> receipt = chainRpc.getTransactionReceipt(txHash);
			if (receipt.isEmpty()) return ApiResponse.of(MentoringEscrowResponse.pending());
			MentoringRequestedEventDecoder.Escrowed event = mentoringEventDecoder.decode(
					receipt.get(), escrowAddress, menteeAddress, mentorAddress)
					.orElseThrow(() -> new BusinessException(CommonErrorCode.VALIDATION_FAILED,
							"예치 영수증을 확인하지 못했습니다."));
			return ApiResponse.of(new MentoringEscrowResponse(
					"CONFIRMED", event.requestId().toString(), event.styleId(), event.price(),
					Long.toString(event.deadline())));
		} catch (ChainRpcException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 예치를 확인할 수 없습니다.");
		}
	}

	private record MentoringEscrowResponse(
			String status, String requestId, Integer styleId, Integer price, String deadline
	) {
		static MentoringEscrowResponse pending() {
			return new MentoringEscrowResponse("PENDING", null, null, null, null);
		}
	}

	@GetMapping("/receipts/{txHash}/mentoring-decline")
	ApiResponse<MentoringDeclineResponse> mentoringDecline(
			@PathVariable String txHash,
			@RequestParam String requestId
	) {
		if (txHash == null || !txHash.matches("^0x[0-9a-fA-F]{64}$")
				|| requestId == null || !requestId.matches("^[0-9]{1,78}$")) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
					"Invalid mentoring decline verification request");
		}
		BigInteger escrowRequestId = new BigInteger(requestId);
		if (escrowRequestId.signum() <= 0) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
					"requestId must be positive");
		}
		String escrowAddress = blockchainProperties.contracts().mentoringEscrowAddress();
		if (escrowAddress == null || escrowAddress.isBlank()) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"MentoringEscrow 컨트랙트 주소가 설정되지 않았습니다.");
		}
		try {
			Optional<RpcTransactionReceipt> receipt = chainRpc.getTransactionReceipt(txHash);
			if (receipt.isEmpty()) return ApiResponse.of(new MentoringDeclineResponse("PENDING"));
			if (!mentoringEventDecoder.isDeclined(receipt.get(), escrowAddress, escrowRequestId)) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
						"반환 영수증을 확인하지 못했습니다.");
			}
			return ApiResponse.of(new MentoringDeclineResponse("CONFIRMED"));
		} catch (ChainRpcException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 반환을 확인할 수 없습니다.");
		}
	}

	private record MentoringDeclineResponse(String status) {
	}

	private ResponseEntity<ApiResponse<BlockchainRequestResponse>> response(String requestId, boolean created) {
		return ResponseEntity.status(created ? HttpStatus.ACCEPTED : HttpStatus.OK)
				.body(ApiResponse.of(requestQuery.find(requestId, created)));
	}

	record SignupRewardRequest(Long userId, String walletAddress) {
	}

	record SessionRewardRequest(long claimId, Long userId, String walletAddress, int completedPairs) {
	}

	record GameRewardRequest(long claimId, Long userId, String walletAddress, int amountTokens) {
	}

	record WorkRegistrationRequest(
			long artworkId, int styleId, String contentHash, String metadataHash,
			String origin, String creatorAddress, String metadataUri
	) {
	}

	record MentoringReleaseRequest(long threadId, long escrowRequestId) {
	}

	record MentoringRefundRequest(long threadId, long escrowRequestId) {
	}

	record RewardHashLookup(List<String> requestIds) {
	}
}
