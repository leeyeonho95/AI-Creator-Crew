package com.ssafy.aicc.blockchain.outbox;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.application.BlockchainReceiptService;

/** Restores an outbox event when a confirmed WorkRegistry request has none. */
@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"enabled", "work-registration.enabled"}, havingValue = "true")
class MissingWorkConfirmationReconciler {
	private static final Logger log = LoggerFactory.getLogger(MissingWorkConfirmationReconciler.class);

	private final JdbcClient jdbc;
	private final BlockchainReceiptService receipts;
	private final int batchSize;
	private long cursor;

	MissingWorkConfirmationReconciler(
			JdbcClient jdbc,
			BlockchainReceiptService receipts,
			@Value("${aicc.blockchain.work-registration.reconciliation-batch-size:20}") int batchSize
	) {
		if (batchSize <= 0) throw new IllegalArgumentException("work confirmation batch size must be positive");
		this.jdbc = jdbc;
		this.receipts = receipts;
		this.batchSize = batchSize;
	}

	@Scheduled(
			fixedDelayString = "${aicc.blockchain.work-registration.reconciliation-delay:1m}",
			initialDelayString = "${aicc.blockchain.work-registration.reconciliation-delay:1m}")
	public void reconcile() {
		List<ConfirmedRequest> missing = jdbc.sql("""
				SELECT request.id, request.request_id
				FROM blockchain_requests request
				LEFT JOIN work_registration_confirmation_outbox confirmation
				  ON confirmation.request_id = request.request_id
				WHERE request.id > :cursor
				  AND request.request_type = 'WORK_REGISTRATION'
				  AND request.status = 'CONFIRMED'
				  AND confirmation.id IS NULL
				ORDER BY request.id
				LIMIT :batchSize
				""")
				.param("cursor", cursor)
				.param("batchSize", batchSize)
				.query((row, index) -> new ConfirmedRequest(
						row.getLong("id"), row.getString("request_id")))
				.list();
		if (missing.isEmpty()) {
			cursor = 0;
			return;
		}
		for (ConfirmedRequest request : missing) {
			cursor = request.id();
			try {
				// Receipt verification runs before the outbox insert; no HTTP call is held in a DB transaction.
				receipts.reconcileConfirmedWorkRegistration(request.requestId());
				log.info("Missing work confirmation restored. requestId={}", request.requestId());
			} catch (RuntimeException exception) {
				log.error("Missing work confirmation reconciliation failed. requestId={}",
						request.requestId(), exception);
			}
		}
	}

	private record ConfirmedRequest(long id, String requestId) {
	}
}
