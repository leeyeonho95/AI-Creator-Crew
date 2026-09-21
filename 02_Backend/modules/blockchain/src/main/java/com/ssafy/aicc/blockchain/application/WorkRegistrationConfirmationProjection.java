package com.ssafy.aicc.blockchain.application;

import java.math.BigInteger;
import java.time.OffsetDateTime;

public interface WorkRegistrationConfirmationProjection {

	void confirm(long artworkId, BigInteger workId, OffsetDateTime confirmedAt);
}
