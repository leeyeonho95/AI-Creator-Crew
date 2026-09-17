package com.ssafy.aicc.blockchain.dev;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.blockchain.application.SessionRewardResult;
import com.ssafy.aicc.blockchain.application.SessionRewardService;
import com.ssafy.aicc.blockchain.client.ChainListenerClient;
import com.ssafy.aicc.blockchain.client.ListenerSubmissionResponse;
import com.ssafy.aicc.blockchain.client.SessionRewardRequest;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 실제 chain-listener 연결을 사람이 확인하기 위한 local 전용 API.
 * 업무용 보상 흐름과 달리 DB Request를 만들지 않고 listener Client만 직접 검증한다.
 */
@Profile("local")
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
@Tag(name = "Local Blockchain Test", description = "local 프로필 전용 chain-listener 연결 검증 API")
@RestController
class LocalBlockchainRewardTestController {

	private final ChainListenerClient chainListenerClient;
	private final SessionRewardService sessionRewardService;
	private final long testClaimIdMin;
	private final long testClaimIdMax;

	LocalBlockchainRewardTestController(
			ChainListenerClient chainListenerClient,
			SessionRewardService sessionRewardService,
			@Value("${aicc.blockchain.test.claim-id-min}") long testClaimIdMin,
			@Value("${aicc.blockchain.test.claim-id-max}") long testClaimIdMax
	) {
		if (testClaimIdMin <= 0 || testClaimIdMax < testClaimIdMin) {
			throw new IllegalStateException("Blockchain test claim ID range is invalid");
		}
		this.chainListenerClient = chainListenerClient;
		this.sessionRewardService = sessionRewardService;
		this.testClaimIdMin = testClaimIdMin;
		this.testClaimIdMax = testClaimIdMax;
	}

	@Operation(summary = "세션 보상 listener 호출", description = "실제 트랜잭션을 전송하는 local 전용 검증 API")
	@PostMapping("/dev/blockchain/session-reward")
	ApiResponse<ListenerSubmissionResponse> claimSessionReward(@Valid @RequestBody SessionRewardTestRequest request) {
		requireTestClaimId(request.sessionId());
		ListenerSubmissionResponse response = chainListenerClient.claimSessionReward(
				new SessionRewardRequest(request.voterAddress(), request.sessionId(), request.pairCount()));
		return ApiResponse.of(response);
	}

	@Operation(summary = "세션 보상 Request 저장", description = "실제 체인 호출 없이 멱등 Request만 DB에 저장")
	@PostMapping("/dev/blockchain/session-reward-requests")
	ApiResponse<SessionRewardResult> saveSessionRewardRequest(
			@Valid @RequestBody SessionRewardTestRequest request
	) {
		requireTestClaimId(request.sessionId());
		return ApiResponse.of(sessionRewardService.request(
				request.sessionId(), request.voterAddress(), request.pairCount()));
	}

	private void requireTestClaimId(long claimId) {
		if (claimId < testClaimIdMin || claimId > testClaimIdMax) {
			throw new BusinessException(
					CommonErrorCode.VALIDATION_FAILED,
					"테스트 청구 ID는 " + testClaimIdMin + "~" + testClaimIdMax + " 범위여야 합니다.");
		}
	}

	record SessionRewardTestRequest(
			@NotBlank @Pattern(regexp = "^0x[0-9a-fA-F]{40}$") String voterAddress,
			@Schema(description = "local 수동 테스트 전용 청구 ID", example = "9000000000000") long sessionId,
			@Min(1) @Max(65535) int pairCount
	) {
	}
}
