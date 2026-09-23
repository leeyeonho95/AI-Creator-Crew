package com.ssafy.aicc.blockchain.application;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.client.ChainListenerClient;
import com.ssafy.aicc.blockchain.client.ChainListenerException;
import com.ssafy.aicc.blockchain.client.ChainListenerFailure;
import com.ssafy.aicc.blockchain.client.GameRewardRequest;
import com.ssafy.aicc.blockchain.client.ListenerSubmissionResponse;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;

/**
 * 만들어 둔 게임 보상 요청을 listener 로 제출한다.
 *
 * <p>{@link SessionRewardSubmissionService} 와 같은 규칙이다. listener 가 <b>거절</b>로 답하면
 * ({@code REJECTED}·{@code CONFLICT}) 다시 보내지 않는다 — 같은 요청을 반복해도 결과가 같다.
 * 그 밖의 실패는 {@code UNKNOWN} 으로 남긴다. <b>실패로 단정하지 않는 것이 중요하다</b> — 연결이
 * 끊겼을 뿐 트랜잭션은 이미 체인에 올라갔을 수 있고, 그때 재제출하면 두 번 지급된다.
 * 확정은 영수증 폴링({@code BlockchainReceiptPollingService})이 맡는다.
 */
@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class GameRewardSubmissionService {

	private final ChainListenerClient chainListenerClient;
	private final BlockchainSubmissionTransaction submissionTransaction;
	private final BlockchainProperties properties;

	public GameRewardSubmissionService(
			ChainListenerClient chainListenerClient,
			BlockchainSubmissionTransaction submissionTransaction,
			BlockchainProperties properties
	) {
		this.chainListenerClient = chainListenerClient;
		this.submissionTransaction = submissionTransaction;
		this.properties = properties;
	}

	public GameRewardSubmission submit(String requestId) {
		BlockchainSubmissionTransaction.GameRewardPreparation preparation =
				submissionTransaction.prepareGameReward(requestId, properties.chainId());
		try {
			ListenerSubmissionResponse response = chainListenerClient.claimGameReward(
					new GameRewardRequest(
							preparation.walletAddress(),
							preparation.claimId(),
							// listener 는 10진 토큰 문자열만 받는다. 숫자로 보내면 VALIDATION_ERROR 다
							String.valueOf(preparation.amountTokens())));
			submissionTransaction.markSubmitted(preparation, response.txHash(), now());
			return new GameRewardSubmission(
					requestId, BlockchainRequestStatus.SUBMITTED, response.txHash(), null);
		} catch (ChainListenerException exception) {
			String errorCode = exception.externalCode() != null
					? exception.externalCode()
					: exception.failure().name();
			if (isPermanentRejection(exception.failure())) {
				submissionTransaction.markRejected(preparation, errorCode, now());
				return new GameRewardSubmission(
						requestId, BlockchainRequestStatus.REJECTED, null, errorCode);
			}

			submissionTransaction.markUnknown(preparation, errorCode);
			return new GameRewardSubmission(
					requestId, BlockchainRequestStatus.UNKNOWN, null, errorCode);
		}
	}

	private static boolean isPermanentRejection(ChainListenerFailure failure) {
		return failure == ChainListenerFailure.REJECTED || failure == ChainListenerFailure.CONFLICT;
	}

	private static OffsetDateTime now() {
		return OffsetDateTime.now(ZoneOffset.UTC);
	}
}
