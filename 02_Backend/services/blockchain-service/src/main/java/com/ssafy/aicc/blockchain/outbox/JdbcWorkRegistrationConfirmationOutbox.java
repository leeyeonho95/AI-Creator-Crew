package com.ssafy.aicc.blockchain.outbox;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.ssafy.aicc.blockchain.application.BlockchainSubmissionStateException;
import com.ssafy.aicc.blockchain.application.WorkRegistrationConfirmationOutbox;

@Repository
public class JdbcWorkRegistrationConfirmationOutbox implements WorkRegistrationConfirmationOutbox {
	private static final String EVENT_PREFIX = "work-registration-confirmed:";

	private final JdbcClient jdbc;

	public JdbcWorkRegistrationConfirmationOutbox(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void record(String requestId, long artworkId, BigInteger workId, OffsetDateTime confirmedAt) {
		if (requestId == null || requestId.isBlank() || artworkId <= 0
				|| workId == null || workId.signum() <= 0 || confirmedAt == null) {
			throw new IllegalArgumentException("invalid work registration confirmation");
		}
		int inserted = jdbc.sql("""
				INSERT INTO work_registration_confirmation_outbox
				    (event_id, request_id, artwork_id, work_id, confirmed_at)
				VALUES (:eventId, :requestId, :artworkId, :workId, :confirmedAt)
				ON CONFLICT (request_id) DO NOTHING
				""")
				.param("eventId", EVENT_PREFIX + requestId)
				.param("requestId", requestId)
				.param("artworkId", artworkId)
				.param("workId", new BigDecimal(workId))
				.param("confirmedAt", confirmedAt)
				.update();
		if (inserted == 1) return;

		StoredConfirmation existing = jdbc.sql("""
				SELECT artwork_id, work_id, confirmed_at
				FROM work_registration_confirmation_outbox
				WHERE request_id = :requestId
				""")
				.param("requestId", requestId)
				.query((row, index) -> new StoredConfirmation(
						row.getLong("artwork_id"), row.getBigDecimal("work_id").toBigIntegerExact(),
						row.getObject("confirmed_at", OffsetDateTime.class)))
				.single();
		if (existing.artworkId() != artworkId || !existing.workId().equals(workId)
				|| !existing.confirmedAt().toInstant()
						.equals(confirmedAt.truncatedTo(ChronoUnit.MICROS).toInstant())) {
			throw new BlockchainSubmissionStateException(
					"work registration confirmation conflicts with an existing outbox event");
		}
	}

	private record StoredConfirmation(long artworkId, BigInteger workId, OffsetDateTime confirmedAt) {
	}
}
