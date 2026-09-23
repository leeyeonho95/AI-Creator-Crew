package com.ssafy.aicc.artwork.internal;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
@ConditionalOnProperty(prefix = "aicc.work-confirmation.receiver", name = "enabled", havingValue = "true")
class ArtworkRegistrationInbox {
	private static final String EVENT_PREFIX = "work-registration-confirmed:";
	private static final String REQUEST_PREFIX = "work:register:";

	private final ArtworkRepository artworks;
	private final JdbcClient jdbc;

	ArtworkRegistrationInbox(ArtworkRepository artworks, JdbcClient jdbc) {
		this.artworks = artworks;
		this.jdbc = jdbc;
	}

	@Transactional
	public void accept(
			int schemaVersion, String eventId, String requestId,
			long artworkId, BigInteger workId, OffsetDateTime confirmedAt
	) {
		if (schemaVersion != 1 || artworkId <= 0
				|| workId == null || workId.signum() <= 0 || workId.bitLength() > 256
				|| confirmedAt == null || requestId == null
				|| !requestId.equals(REQUEST_PREFIX + artworkId)
				|| !EVENT_PREFIX.concat(requestId).equals(eventId)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		// Lock the Artwork before checking the inbox so concurrent deliveries serialize.
		Artwork artwork = artworks.findByIdForUpdate(artworkId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		StoredEvent existing = jdbc.sql("""
				SELECT event_id, artwork_id, work_id, confirmed_at
				FROM artwork_registration_inbox
				WHERE request_id = :requestId
				""")
				.param("requestId", requestId)
				.query((row, index) -> new StoredEvent(
						row.getString("event_id"), row.getLong("artwork_id"),
						row.getBigDecimal("work_id").toBigIntegerExact(),
						row.getObject("confirmed_at", OffsetDateTime.class)))
				.optional()
				.orElse(null);
		if (existing != null) {
			if (!existing.eventId().equals(eventId)
					|| existing.artworkId() != artworkId || !existing.workId().equals(workId)
					|| !existing.confirmedAt().toInstant()
							.equals(confirmedAt.truncatedTo(ChronoUnit.MICROS).toInstant())) {
				throw new BusinessException(CommonErrorCode.CONFLICT,
						"같은 작품 등록 이벤트에 다른 값이 전달되었습니다.");
			}
			return;
		}
		try {
			artwork.recordOnchainRegistration(workId, confirmedAt);
		} catch (IllegalStateException exception) {
			throw new BusinessException(CommonErrorCode.CONFLICT,
					"작품이 다른 온체인 ID에 이미 연결되어 있습니다.");
		}
		jdbc.sql("""
				INSERT INTO artwork_registration_inbox
				    (event_id, request_id, schema_version, artwork_id, work_id, confirmed_at)
				VALUES (:eventId, :requestId, :schemaVersion, :artworkId, :workId, :confirmedAt)
				""")
				.param("eventId", eventId)
				.param("requestId", requestId)
				.param("schemaVersion", schemaVersion)
				.param("artworkId", artworkId)
				.param("workId", new BigDecimal(workId))
				.param("confirmedAt", confirmedAt)
				.update();
	}

	private record StoredEvent(
			String eventId, long artworkId, BigInteger workId, OffsetDateTime confirmedAt
	) {
	}
}
