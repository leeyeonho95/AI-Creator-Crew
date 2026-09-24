package com.ssafy.aicc.mentoring.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.mentoring.adapter.MentoringBlockchainClient;
import com.ssafy.aicc.mentoring.adapter.MentoringBlockchainClient.ReprocessSnapshot;
import com.ssafy.aicc.mentoring.domain.MentoringStatus;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.repository.MentoringThreadRepository;

/**
 * 멘토링 지급·반환이 체인에서 REJECTED·VOIDED 로 끝난 건의 운영 목록과 재처리(6단계 정책 9).
 *
 * <p><b>자동으로 다시 보내지 않는다.</b> 운영자가 사유를 적고 누를 때만 Blockchain Service 에 재처리를 묻는다. 그쪽이 체인의 에스크로
 * 상태를 먼저 대조하고 미지급(Requested)일 때만 같은 요청을 다시 연다(REOPENED). 그때 여기서 실패 표시를 지워 reconciler 가 새
 * 시도의 결과를 받게 한다. 체인이 미지급이 아니면(INVESTIGATE) 아무것도 바꾸지 않고 조사 대상으로 남긴다.
 *
 * <p><b>이미 다시 열린 요청(NOT_FAILED, 요청 상태가 REJECTED·VOIDED 가 아님)도 표시를 지운다.</b> Blockchain 은 다시 열었는데
 * 응답이 늦어 여기서 503 으로 끝난 경우를 되살리는 길이다 — 운영자가 한 번 더 누르면 된다. 지워도 reconciler 가 요청 상태를 다시
 * 판정하므로(REJECTED·VOIDED 면 다시 표시한다) 안전하다.
 *
 * <p>감사 기록(V54)은 결과와 상관없이 남기고, 표시 지우기와 따로 커밋한다 — 표시 지우기가 실패해도 누가 무엇을 눌렀는지는 남는다.
 * 스레드 상태를 손으로 바꾸지 않는다.
 */
@Service
public class MentoringChainFailureService {

	private static final Logger log = LoggerFactory.getLogger(MentoringChainFailureService.class);
	private static final int MAX_LIST = 200;

	private final MentoringThreadRepository threads;
	private final ObjectProvider<MentoringBlockchainClient> blockchain;
	private final JdbcClient jdbc;
	private final TransactionTemplate transactions;

	public MentoringChainFailureService(MentoringThreadRepository threads,
			ObjectProvider<MentoringBlockchainClient> blockchain, JdbcClient jdbc, TransactionTemplate transactions) {
		this.threads = threads;
		this.blockchain = blockchain;
		this.jdbc = jdbc;
		this.transactions = transactions;
	}

	/** 체인에서 끝난 실패가 표시된 스레드. 오래된 것부터 */
	public List<Failure> failures() {
		return jdbc.sql("""
						SELECT t.id, t.status, t.escrow_request_id, t.chain_failure_status, t.chain_failed_at,
						       (SELECT a.outcome FROM mentoring.chain_reprocess_audits a
						         WHERE a.thread_id = t.id ORDER BY a.created_at DESC, a.id DESC LIMIT 1) AS last_outcome
						  FROM mentoring.mentoring_threads t
						 WHERE t.chain_failed_at IS NOT NULL
						 ORDER BY t.chain_failed_at, t.id
						 LIMIT :limit
						""")
				.param("limit", MAX_LIST)
				.query((rs, row) -> new Failure(
						String.valueOf(rs.getLong("id")),
						kind(rs.getString("status")),
						rs.getBigDecimal("escrow_request_id").toBigInteger().toString(),
						rs.getString("chain_failure_status"),
						rs.getObject("chain_failed_at", OffsetDateTime.class).toInstant(),
						rs.getString("last_outcome")))
				.list();
	}

	/**
	 * @throws BusinessException 실패 표시가 없는 스레드면 409, Blockchain Service·체인을 확인할 수 없으면 503(감사 기록은 남는다)
	 */
	public Reprocessed reprocess(long threadId, long operatorId, String reason) {
		MentoringThread thread = threads.findById(threadId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND, "요청을 찾을 수 없습니다."));
		if (thread.getChainFailureStatus() == null || thread.getEscrowRequestId() == null) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "체인에서 실패로 끝난 지급·반환이 아닙니다.");
		}
		String kind = kind(thread.getStatus().name());
		if (thread.getEscrowRequestId().bitLength() > 62) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "처리할 수 없는 예치 번호입니다. 조사 대상입니다.");
		}
		long escrowRequestId = thread.getEscrowRequestId().longValueExact();
		MentoringBlockchainClient client = blockchain.getIfAvailable();
		ReprocessSnapshot result;
		try {
			if (client == null) {
				throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "체인 연동이 꺼져 있습니다.");
			}
			result = client.reprocess("RELEASE".equals(kind), escrowRequestId, "admin:" + operatorId);
		} catch (BusinessException unavailable) {
			audit(threadId, kind, escrowRequestId, operatorId, reason, "UNAVAILABLE", null, null);
			throw unavailable;
		}
		audit(threadId, kind, escrowRequestId, operatorId, reason, result.outcome(), result.requestStatus(),
				result.chainStatus());
		if (reopened(result)) {
			transactions.executeWithoutResult(status -> threads.findById(threadId)
					.ifPresent(MentoringThread::clearChainFailure));
		}
		log.warn("MENTORING_REPROCESS threadId={} kind={} outcome={} requestStatus={} chainStatus={} operatorId={}",
				threadId, kind, result.outcome(), result.requestStatus(), result.chainStatus(), operatorId);
		return new Reprocessed(String.valueOf(threadId), kind, result.outcome(), result.requestStatus(),
				result.chainStatus());
	}

	private void audit(long threadId, String kind, long escrowRequestId, long operatorId, String reason, String outcome,
			String requestStatus, String chainStatus) {
		jdbc.sql("""
						INSERT INTO mentoring.chain_reprocess_audits (thread_id, kind, escrow_request_id, operator_id, reason,
						                                              outcome, request_status, chain_status)
						VALUES (:threadId, :kind, :escrow, :operator, :reason, :outcome, :requestStatus, :chainStatus)
						""")
				.param("threadId", threadId)
				.param("kind", kind)
				.param("escrow", escrowRequestId)
				.param("operator", operatorId)
				.param("reason", reason)
				.param("outcome", outcome)
				.param("requestStatus", requestStatus)
				.param("chainStatus", chainStatus)
				.update();
	}

	/** 이번에 다시 열었거나, 이미 다시 열려 끝난 실패가 아니다 — reconciler 가 다시 판정하게 표시를 지운다 */
	private static boolean reopened(ReprocessSnapshot result) {
		return "REOPENED".equals(result.outcome())
				|| ("NOT_FAILED".equals(result.outcome()) && result.requestStatus() != null
						&& !"REJECTED".equals(result.requestStatus()) && !"VOIDED".equals(result.requestStatus()));
	}

	/** 답변된 건의 실패는 지급, 그 밖(기한 만료)은 반환이다 */
	private static String kind(String status) {
		return MentoringStatus.ANSWERED.name().equals(status) ? "RELEASE" : "REFUND";
	}

	/** @param lastOutcome 마지막 재처리 결과. 누른 적이 없으면 null */
	public record Failure(String threadId, String kind, String escrowRequestId, String chainFailureStatus,
			Instant failedAt, String lastOutcome) {
	}

	public record Reprocessed(String threadId, String kind, String outcome, String requestStatus, String chainStatus) {
	}
}
