package com.ssafy.aicc.blockchain.dev;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.blockchain.client.ChainListenerClient;
import com.ssafy.aicc.blockchain.client.ListenerSubmissionResponse;
import com.ssafy.aicc.blockchain.client.SessionRewardRequest;
import com.ssafy.aicc.common.api.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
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

	LocalBlockchainRewardTestController(ChainListenerClient chainListenerClient) {
		this.chainListenerClient = chainListenerClient;
	}

	@Operation(summary = "세션 보상 listener 호출", description = "실제 트랜잭션을 전송하는 local 전용 검증 API")
	@PostMapping("/dev/blockchain/session-reward")
	ApiResponse<ListenerSubmissionResponse> claimSessionReward(@Valid @RequestBody SessionRewardTestRequest request) {
		ListenerSubmissionResponse response = chainListenerClient.claimSessionReward(
				new SessionRewardRequest(request.voterAddress(), request.sessionId(), request.pairCount()));
		return ApiResponse.of(response);
	}

	record SessionRewardTestRequest(
			@NotBlank @Pattern(regexp = "^0x[0-9a-fA-F]{40}$") String voterAddress,
			@Min(0) long sessionId,
			@Min(1) @Max(65535) int pairCount
	) {
	}
}
