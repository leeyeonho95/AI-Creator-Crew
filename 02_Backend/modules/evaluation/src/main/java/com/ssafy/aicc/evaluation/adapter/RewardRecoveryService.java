package com.ssafy.aicc.evaluation.adapter;

import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.adapter.RewardDispatchLedger.FailedClaim;
import com.ssafy.aicc.evaluation.adapter.RewardDispatchLedger.Kind;
import com.ssafy.aicc.evaluation.reward.RewardRequestClient;
import com.ssafy.aicc.evaluation.reward.RewardRequestClient.RewardRequest;

/**
 * 보상 청구 운영 재처리(결정 #33). FAILED 로 닫힌 청구를 관리자가 보고 같은 claimId 로 다시 보낸다.
 *
 * <p>다시 열기 전에 Blockchain Service 에 같은 요청({@code reward:session|game:<claimId>})이 이미 있는지 본다. 있으면 전달된
 * 것으로 닫고 다시 보내지 않는다(확정·거절은 Blockchain Service 의 요청 상태가 정본이다). 없으면 PENDING 으로 되돌려
 * 재전송 worker 가 <b>같은 claimId</b> 로 보낸다 — 청구 번호를 새로 만들지 않으므로 중복 지급이 없다. 제재 보류·지갑 없음·
 * 비활성은 재처리 대상이 아니다.
 */
@Service
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
public class RewardRecoveryService {

	private static final Logger log = LoggerFactory.getLogger(RewardRecoveryService.class);

	private final RewardDispatchLedger ledger;
	private final RewardRequestClient blockchain;

	RewardRecoveryService(RewardDispatchLedger ledger, RewardRequestClient blockchain) {
		this.ledger = ledger;
		this.blockchain = blockchain;
	}

	/** @param status 청구 결과 상태(V47). 기본은 재처리 대상인 FAILED */
	public FailedPage claims(Kind kind, String status, int page, int size) {
		return new FailedPage(ledger.byStatus(kind, status, (page - 1) * size, size), ledger.countByStatus(kind, status));
	}

	/**
	 * @throws BusinessException 청구가 없으면 404, FAILED 가 아니면 409, Blockchain Service 를 확인할 수 없으면 503
	 */
	public RetryResult retry(Kind kind, long claimId, long adminId) {
		String status = ledger.status(kind, claimId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		if (!"FAILED".equals(status)) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "실패한 청구만 다시 보낼 수 있습니다.");
		}
		String requestId = (kind == Kind.SESSION ? "reward:session:" : "reward:game:") + claimId;
		Optional<RewardRequest> existing = blockchain.find(requestId);
		if (existing.isPresent()) {
			ledger.markFailedDelivered(kind, claimId, "MANUAL_CHECK: already " + existing.get().status());
			log.info("재처리 요청한 보상 청구가 이미 Blockchain Service 에 있어 전달로 닫는다 kind={} claimId={} status={} admin={}",
					kind, claimId, existing.get().status(), adminId);
			return new RetryResult(claimId, "ALREADY_ACCEPTED", existing.get().status());
		}
		if (!ledger.reopen(kind, claimId, "MANUAL_RETRY by admin " + adminId)) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "실패한 청구만 다시 보낼 수 있습니다.");
		}
		log.info("보상 청구를 같은 claimId 로 다시 보낸다 kind={} claimId={} admin={}", kind, claimId, adminId);
		return new RetryResult(claimId, "REQUEUED", null);
	}

	public record FailedPage(List<FailedClaim> items, long total) {
	}

	/**
	 * @param result           {@code REQUEUED}(재전송 worker 가 곧 보낸다) 또는 {@code ALREADY_ACCEPTED}(이미 접수돼 있어 닫음)
	 * @param blockchainStatus 이미 접수돼 있었을 때 그 요청 상태
	 */
	public record RetryResult(long claimId, String result, String blockchainStatus) {
	}
}
