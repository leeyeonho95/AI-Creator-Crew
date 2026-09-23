package com.ssafy.aicc.blockchain.outbox;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.blockchain.outbox.WorkConfirmationOutboxRepository.PendingConfirmation;

@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"enabled", "work-confirmation.relay-enabled"}, havingValue = "true")
class WorkConfirmationRelay {
	private static final Logger log = LoggerFactory.getLogger(WorkConfirmationRelay.class);

	private final WorkConfirmationOutboxRepository outbox;
	private final WorkConfirmationClient client;
	private final WorkConfirmationRelayProperties properties;

	WorkConfirmationRelay(
			WorkConfirmationOutboxRepository outbox,
			WorkConfirmationClient client,
			WorkConfirmationRelayProperties properties
	) {
		this.outbox = outbox;
		this.client = client;
		this.properties = properties;
	}

	@Scheduled(
			fixedDelayString = "${aicc.blockchain.work-confirmation.fixed-delay:10s}",
			initialDelayString = "${aicc.blockchain.work-confirmation.fixed-delay:10s}")
	public void deliverPending() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		for (PendingConfirmation event : outbox.due(now, properties.batchSize())) {
			OffsetDateTime claimTime = OffsetDateTime.now(ZoneOffset.UTC);
			OffsetDateTime leaseUntil = claimTime.plus(properties.leaseDuration());
			if (!outbox.reserve(event, claimTime, leaseUntil)) continue;
			try {
				// No DB transaction is held while waiting for Artwork.
				client.deliver(event);
				outbox.markDelivered(event, OffsetDateTime.now(ZoneOffset.UTC));
			} catch (RestClientResponseException exception) {
				int status = exception.getStatusCode().value();
				if (status == 400 || status == 409) {
					outbox.markRejected(event, OffsetDateTime.now(ZoneOffset.UTC), status);
					log.error("Artwork confirmation rejected permanently. eventId={}, status={}",
							event.eventId(), status);
				} else {
					retry(event, exception);
				}
			} catch (RuntimeException exception) {
				retry(event, exception);
			}
		}
	}

	private void retry(PendingConfirmation event, RuntimeException exception) {
		log.warn("Artwork confirmation delivery failed. eventId={}, errorType={}",
				event.eventId(), exception.getClass().getSimpleName());
		outbox.retryAfter(event, OffsetDateTime.now(ZoneOffset.UTC).plus(properties.retryDelay()));
	}
}
