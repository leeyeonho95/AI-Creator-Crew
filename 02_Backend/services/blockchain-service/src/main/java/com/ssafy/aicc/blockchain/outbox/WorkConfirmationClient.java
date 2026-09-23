package com.ssafy.aicc.blockchain.outbox;

import org.springframework.web.client.RestClient;

import com.ssafy.aicc.blockchain.outbox.WorkConfirmationOutboxRepository.PendingConfirmation;
import com.ssafy.aicc.common.trace.TraceIdContext;

class WorkConfirmationClient {
	private final RestClient client;

	WorkConfirmationClient(RestClient client) {
		this.client = client;
	}

	void deliver(PendingConfirmation event) {
		client.post()
				.uri("/internal/v1/artworks/registrations/confirmed")
				.header("X-Trace-Id", TraceIdContext.currentOrCreate())
				.body(new ConfirmationBody(
						1, event.eventId(), event.requestId(), event.artworkId(),
						event.workId().toString(), event.confirmedAt()))
				.retrieve()
				.toBodilessEntity();
	}

	private record ConfirmationBody(
			int schemaVersion,
			String eventId,
			String requestId,
			long artworkId,
			String workId,
			java.time.OffsetDateTime confirmedAt
	) {
	}
}
