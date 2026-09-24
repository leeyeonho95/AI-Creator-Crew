package com.ssafy.aicc.blockchain.application;

import java.math.BigInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;

/**
 * 멘토링 지급·반환 요청이 {@code REJECTED}·{@code VOIDED} 로 끝난 뒤의 운영 재처리(6단계 정책 9).
 *
 * <p><b>자동으로 다시 보내지 않는다.</b> 운영자가 부를 때만, 그리고 <b>체인에서 에스크로가 아직 잠겨 있을 때(Requested)만</b> 같은
 * 요청을 다시 연다 — 다음 제출은 같은 요청의 새 시도로 나가고, 컨트랙트도 Requested 가 아니면 되돌린다. 체인이 이미 지급·반환·
 * 거절됐다고 하거나(DB 와 체인이 어긋남) 에스크로가 없다고 하면 아무것도 바꾸지 않고 조사 대상으로 돌려준다. DB 의 상태를 손으로
 * 바꾸는 SQL 은 쓰지 않는다.
 *
 * <p>체인 조회는 트랜잭션 밖에서 한다(외부 대기로 행 잠금을 붙잡지 않는다). 여는 트랜잭션에서 상태를 다시 본다.
 */
@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class MentoringChainReprocessService {

	private static final Logger log = LoggerFactory.getLogger(MentoringChainReprocessService.class);

	/** {@code MentoringEscrow.Status} 순서 */
	private static final String[] CHAIN_STATUSES = {"NONE", "REQUESTED", "RELEASED", "DECLINED", "REFUNDED"};

	private final BlockchainRequestRepository requests;
	private final ChainRpcClient chain;
	private final BlockchainProperties properties;
	private final TransactionTemplate transactions;

	public MentoringChainReprocessService(BlockchainRequestRepository requests, ChainRpcClient chain,
			BlockchainProperties properties, TransactionTemplate transactions) {
		this.requests = requests;
		this.chain = chain;
		this.properties = properties;
		this.transactions = transactions;
	}

	/**
	 * @throws com.ssafy.aicc.blockchain.client.ChainRpcException 체인을 읽지 못하면. 아무것도 바꾸지 않았다
	 */
	public Result reprocess(Kind kind, long escrowRequestId, String operator) {
		BlockchainRequest found = requests.findByRequestTypeAndReferenceTypeAndReferenceId(
				kind.type, BlockchainReferenceType.MENTORING_ESCROW, Long.toString(escrowRequestId)).orElse(null);
		if (found == null) {
			return new Result(null, Outcome.NOT_FOUND, null, null);
		}
		if (!terminalFailure(found.getStatus())) {
			return new Result(found.getRequestId(), Outcome.NOT_FAILED, found.getStatus().name(), null);
		}
		String escrowAddress = properties.contracts().mentoringEscrowAddress();
		if (escrowAddress == null || escrowAddress.isBlank()) {
			throw new IllegalStateException("MentoringEscrow address is not configured");
		}
		String chainStatus = CHAIN_STATUSES[chain.mentoringEscrowStatus(escrowAddress, BigInteger.valueOf(escrowRequestId))];
		if (!"REQUESTED".equals(chainStatus)) {
			log.warn("MENTORING_REPROCESS_INVESTIGATE 체인 상태가 미지급이 아니라 다시 열지 않는다 requestId={} requestStatus={} "
					+ "chainStatus={} operator={}", found.getRequestId(), found.getStatus(), chainStatus, operator);
			return new Result(found.getRequestId(), Outcome.INVESTIGATE, found.getStatus().name(), chainStatus);
		}
		Result reopened = transactions.execute(status -> {
			BlockchainRequest locked = requests.findByRequestIdForUpdate(found.getRequestId()).orElse(null);
			if (locked == null) {
				return new Result(found.getRequestId(), Outcome.NOT_FOUND, null, chainStatus);
			}
			// 체인을 읽는 동안 누가 손댔을 수 있다. 상태를 다시 본다
			if (!terminalFailure(locked.getStatus())) {
				return new Result(locked.getRequestId(), Outcome.NOT_FAILED, locked.getStatus().name(), chainStatus);
			}
			String previous = locked.getStatus().name();
			locked.reopenAfterChainCheck();
			return new Result(locked.getRequestId(), Outcome.REOPENED, previous, chainStatus);
		});
		if (reopened.outcome() == Outcome.REOPENED) {
			log.warn("MENTORING_REPROCESS_REOPENED 체인 미지급을 확인하고 요청을 다시 열었다 requestId={} previous={} operator={}",
					reopened.requestId(), reopened.requestStatus(), operator);
		}
		return reopened;
	}

	private static boolean terminalFailure(BlockchainRequestStatus status) {
		return status == BlockchainRequestStatus.REJECTED || status == BlockchainRequestStatus.VOIDED;
	}

	public enum Kind {
		RELEASE(BlockchainRequestType.MENTORING_RELEASE),
		REFUND(BlockchainRequestType.MENTORING_REFUND);

		private final BlockchainRequestType type;

		Kind(BlockchainRequestType type) {
			this.type = type;
		}
	}

	/**
	 * @param outcome       REOPENED(체인 미지급 확인 뒤 다시 엶), INVESTIGATE(체인이 미지급이 아님 — 바꾸지 않음), NOT_FAILED(끝난 실패가
	 *                      아님 — 바꾸지 않음), NOT_FOUND(요청 없음)
	 * @param requestStatus 다시 열기 전의 요청 상태
	 * @param chainStatus   체인의 에스크로 상태. 읽지 않았으면 null
	 */
	public record Result(String requestId, Outcome outcome, String requestStatus, String chainStatus) {
	}

	public enum Outcome {
		REOPENED, INVESTIGATE, NOT_FAILED, NOT_FOUND
	}
}
