package com.ssafy.aicc.artwork.internal;

import java.math.BigInteger;
import java.time.OffsetDateTime;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;

@RestController
@RequestMapping("/internal/v1/artworks/registrations")
@ConditionalOnProperty(prefix = "aicc.work-confirmation.receiver", name = "enabled", havingValue = "true")
class ArtworkRegistrationConfirmationController {
	private final ArtworkRegistrationInbox inbox;
	private final ArtworkInternalKeyFilter internalKey;

	ArtworkRegistrationConfirmationController(
			ArtworkRegistrationInbox inbox, ArtworkInternalKeyFilter internalKey
	) {
		this.inbox = inbox;
		this.internalKey = internalKey;
	}

	@PostMapping("/confirmed")
	ApiResponse<AcceptedEvent> confirmed(
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody ConfirmationEvent event
	) {
		internalKey.requireKey(key);
		inbox.accept(event.schemaVersion(), event.eventId(), event.requestId(), event.artworkId(),
				event.workId(), event.confirmedAt());
		return ApiResponse.of(new AcceptedEvent(event.eventId()));
	}

	record ConfirmationEvent(
			int schemaVersion, String eventId, String requestId, long artworkId,
			BigInteger workId, OffsetDateTime confirmedAt
	) {
	}

	record AcceptedEvent(String eventId) {
	}
}
