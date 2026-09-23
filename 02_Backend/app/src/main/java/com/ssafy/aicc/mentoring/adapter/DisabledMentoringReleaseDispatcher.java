package com.ssafy.aicc.mentoring.adapter;

import java.math.BigInteger;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import com.ssafy.aicc.mentoring.service.MentoringReleaseDispatcher;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
class DisabledMentoringReleaseDispatcher implements MentoringReleaseDispatcher {
	@Override
	public String release(long threadId, BigInteger escrowRequestId) {
		throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Blockchain Service is not configured");
	}
}
