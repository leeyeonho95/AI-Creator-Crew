package com.ssafy.aicc.mentoring.service;

import java.math.BigInteger;

public record MentoringAnsweredEvent(long threadId, BigInteger escrowRequestId) {
}
