package com.ssafy.aicc.artwork.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.service.PromptUnlockLookup;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * artwork-service 가 작품 상세의 판매 프롬프트를 보여 줄지 묻는다(MSA 3b). 열람권({@code prompt_unlocks})은 구매 확인
 * (Blockchain)과 함께 app 에 남아 있어 여기서 답한다. Rating·출품작 내부 API 는 4단계에 Evaluation 모듈
 * ({@code EvaluationArtworkInternalController})로 옮겼다.
 *
 * <p>키는 여기서 본다(필터·원본 URI 접두사로 막지 않는다). 키가 비면 모든 요청을 거절하되 기동은 막지 않는다.
 */
@RestController
class PromptUnlockInternalController {

	private static final Logger log = LoggerFactory.getLogger(PromptUnlockInternalController.class);

	private final PromptUnlockLookup promptUnlocks;
	private final byte[] expectedKey;

	PromptUnlockInternalController(
			PromptUnlockLookup promptUnlocks,
			@Value("${AICC_SERVICE_INTERNAL_KEY:}") String key
	) {
		this.promptUnlocks = promptUnlocks;
		this.expectedKey = key == null || key.isBlank() ? null : key.getBytes(StandardCharsets.UTF_8);
		if (expectedKey == null) {
			log.warn("AICC_SERVICE_INTERNAL_KEY 가 없어 열람권 내부 API 가 모든 요청을 거절한다");
		}
	}

	/** 이 사람이 이 작품의 판매 프롬프트를 샀는가. 서버에 기록된 열람권만 본다(체인을 타지 않는다) */
	@GetMapping("/internal/v1/prompt-unlocks/{artworkId}/buyers/{viewerId}")
	ApiResponse<UnlockResponse> unlocked(
			@PathVariable("artworkId") long artworkId,
			@PathVariable("viewerId") long viewerId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		if (expectedKey == null || key == null
				|| !MessageDigest.isEqual(expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
		return ApiResponse.of(new UnlockResponse(promptUnlocks.unlocked(viewerId, artworkId)));
	}

	record UnlockResponse(boolean unlocked) {
	}
}
