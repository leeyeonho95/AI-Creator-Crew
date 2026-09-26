package com.ssafy.aicc.blockchain.application;

import java.math.BigInteger;
import java.time.OffsetDateTime;

/**
 * Persists a confirmed work-registration fact in the Blockchain Service's
 * local transaction. Delivery to Artwork happens after commit.
 */
public interface WorkRegistrationConfirmationOutbox {
	void record(String requestId, long artworkId, BigInteger workId, OffsetDateTime confirmedAt);
}
